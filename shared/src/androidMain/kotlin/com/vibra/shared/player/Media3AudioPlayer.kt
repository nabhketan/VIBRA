package com.vibra.shared.player

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.vibra.shared.domain.interfaces.AudioPlayer
import com.vibra.shared.domain.model.ABLoopState
import com.vibra.shared.domain.model.PlaybackState
import com.vibra.shared.domain.model.RepeatMode
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class Media3AudioPlayer(context: Context) : AudioPlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _playbackState = MutableStateFlow(PlaybackState())
    override val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            true
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    private var positionJob: Job? = null
    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var boostEnhancer: LoudnessEnhancer? = null
    private var boostSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var crossfadeDurationMs: Int = 0
    private var gaplessEnabled: Boolean = true
    private var isCrossfading: Boolean = false
    private var currentBandsDb: List<Float> = listOf(0f, 0f, 0f, 0f, 0f)
    private var normalizationEnabled: Boolean = false
    private var userVolume: Float = 1.0f

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val headphoneCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            val hasHeadphones = addedDevices?.any {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            } == true
            if (hasHeadphones && _playbackState.value.volumeBoostPercent > 100) {
                setVolumeBoost(100)
            }
        }
    }

    init {
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _playbackState.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                _playbackState.update {
                    it.copy(
                        isBuffering = buffering,
                        durationMs = exoPlayer.duration.coerceAtLeast(it.durationMs)
                    )
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val index = exoPlayer.currentMediaItemIndex
                _playbackState.update { state ->
                    val song = state.queue.getOrNull(index) ?: state.currentSong
                    state.copy(
                        currentSong = song,
                        currentIndex = index,
                        durationMs = song?.durationMs ?: 0L
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                _playbackState.update {
                    it.copy(isPlaying = false, isBuffering = false, error = error.message ?: "Playback error")
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                applyVolumeBoostToSession(audioSessionId, _playbackState.value.volumeBoostPercent)
            }
        })
        audioManager?.registerAudioDeviceCallback(headphoneCallback, null)
        startPositionPolling()
    }

    private fun startPositionPolling() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (isActive) {
                if (exoPlayer.isPlaying) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = exoPlayer.duration.coerceAtLeast(_playbackState.value.durationMs)
                    val loop = _playbackState.value.abLoop
                    if (loop.isActive && loop.pointAMs != null && loop.pointBMs != null && pos >= loop.pointBMs) {
                        exoPlayer.seekTo(loop.pointAMs)
                    } else {
                        _playbackState.update { it.copy(positionMs = pos, durationMs = dur) }
                        if (crossfadeDurationMs >= 1000 && dur > crossfadeDurationMs * 2L && !isCrossfading) {
                            val remaining = dur - pos
                            if (remaining in 100L..crossfadeDurationMs.toLong() && exoPlayer.hasNextMediaItem()) {
                                isCrossfading = true
                                scope.launch {
                                    val steps = 15
                                    val stepMs = (crossfadeDurationMs / 2L / steps).coerceAtLeast(30L)
                                    for (s in steps downTo 1) {
                                        exoPlayer.volume = userVolume * (s.toFloat() / steps)
                                        delay(stepMs)
                                    }
                                    exoPlayer.seekToNextMediaItem()
                                    for (s in 1..steps) {
                                        exoPlayer.volume = userVolume * (s.toFloat() / steps)
                                        delay(stepMs)
                                    }
                                    exoPlayer.volume = userVolume
                                    isCrossfading = false
                                }
                            }
                        }
                    }
                }
                delay(200)
            }
        }
    }

    private fun Song.toMediaItem(): MediaItem {
        val uri = Uri.parse(streamUrl ?: filePath)
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artistName)
            .setAlbumTitle(albumTitle)
            .apply { artworkUri?.let { setArtworkUri(Uri.parse(it)) } }
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }

    override suspend fun playSong(song: Song, queue: List<Song>, startIndex: Int) {
        scope.launch {
            val items = queue.map { it.toMediaItem() }
            _playbackState.update {
                it.copy(
                    currentSong = song,
                    queue = queue,
                    currentIndex = startIndex,
                    isBuffering = true,
                    positionMs = 0L,
                    durationMs = song.durationMs,
                    error = null
                )
            }
            exoPlayer.setMediaItems(items, startIndex, 0L)
            exoPlayer.prepare()
            exoPlayer.play()
        }
    }

    override suspend fun play() {
        scope.launch { exoPlayer.play() }
    }

    override suspend fun pause() {
        scope.launch { exoPlayer.pause() }
    }

    override suspend fun togglePlayPause() {
        scope.launch {
            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
        }
    }

    override suspend fun stop() {
        scope.launch { exoPlayer.stop() }
    }

    override suspend fun seekTo(positionMs: Long) {
        scope.launch {
            exoPlayer.seekTo(positionMs)
            _playbackState.update { it.copy(positionMs = positionMs) }
        }
    }

    override fun getCurrentPositionMs(): Long {
        return runCatching { exoPlayer.currentPosition.coerceAtLeast(0L) }
            .getOrDefault(_playbackState.value.positionMs)
    }

    override suspend fun skipToNext() {
        scope.launch {
            if (exoPlayer.hasNextMediaItem()) {
                exoPlayer.seekToNextMediaItem()
            } else if (_playbackState.value.queue.isNotEmpty()) {
                exoPlayer.seekTo(0, 0L)
            }
        }
    }

    override suspend fun skipToPrevious() {
        scope.launch {
            if (exoPlayer.currentPosition > 3000L) {
                exoPlayer.seekTo(0L)
            } else if (exoPlayer.hasPreviousMediaItem()) {
                exoPlayer.seekToPreviousMediaItem()
            }
        }
    }

    override suspend fun skipToIndex(index: Int) {
        scope.launch {
            if (index in _playbackState.value.queue.indices) {
                exoPlayer.seekTo(index, 0L)
                exoPlayer.play()
            }
        }
    }

    override fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        userVolume = clamped
        scope.launch { exoPlayer.volume = clamped }
        _playbackState.update { it.copy(volume = clamped) }
    }

    override fun setVolumeBoost(percent: Int) {
        val clamped = percent.coerceIn(100, 600)
        _playbackState.update { it.copy(volumeBoostPercent = clamped) }
        scope.launch {
            applyVolumeBoostToSession(exoPlayer.audioSessionId, clamped)
        }
    }

    private fun applyVolumeBoostToSession(sessionId: Int, percent: Int) {
        val clamped = percent.coerceIn(100, 600)
        runCatching {
            if (sessionId != C.AUDIO_SESSION_ID_UNSET) {
                if (boostEnhancer == null || boostSessionId != sessionId) {
                    runCatching { boostEnhancer?.release() }
                    boostEnhancer = LoudnessEnhancer(sessionId)
                    boostSessionId = sessionId
                }
                val gainMb = if (clamped <= 100) 0 else ((clamped - 100) * 3.1f).toInt()
                boostEnhancer?.setTargetGain(gainMb)
                boostEnhancer?.enabled = clamped > 100
            }
        }
    }

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        scope.launch { exoPlayer.playbackParameters = PlaybackParameters(clamped) }
        _playbackState.update { it.copy(playbackSpeed = clamped) }
    }

    override fun setRepeatMode(mode: RepeatMode) {
        scope.launch {
            exoPlayer.repeatMode = when (mode) {
                RepeatMode.OFF -> Player.REPEAT_MODE_OFF
                RepeatMode.ONE -> Player.REPEAT_MODE_ONE
                RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            }
        }
        _playbackState.update { it.copy(repeatMode = mode) }
    }

    override fun setShuffleEnabled(enabled: Boolean) {
        scope.launch { exoPlayer.shuffleModeEnabled = enabled }
        _playbackState.update { it.copy(isShuffleEnabled = enabled) }
    }

    override fun setABLoopPointA(positionMs: Long) {
        _playbackState.update { state ->
            val currentB = state.abLoop.pointBMs
            val isActive = currentB != null && currentB > positionMs
            state.copy(abLoop = state.abLoop.copy(pointAMs = positionMs, isActive = isActive))
        }
    }

    override fun setABLoopPointB(positionMs: Long) {
        _playbackState.update { state ->
            val currentA = state.abLoop.pointAMs
            val isActive = currentA != null && positionMs > currentA
            state.copy(abLoop = state.abLoop.copy(pointBMs = positionMs, isActive = isActive))
        }
    }

    override fun clearABLoop() {
        _playbackState.update { it.copy(abLoop = ABLoopState()) }
    }

    override fun updateABLoop(loopState: ABLoopState) {
        _playbackState.update { it.copy(abLoop = loopState) }
    }

    override fun addToQueue(song: Song) {
        scope.launch { exoPlayer.addMediaItem(song.toMediaItem()) }
        _playbackState.update { it.copy(queue = it.queue + song) }
    }

    override fun removeFromQueue(index: Int) {
        scope.launch {
            if (index in _playbackState.value.queue.indices) {
                exoPlayer.removeMediaItem(index)
            }
        }
        _playbackState.update { state ->
            if (index !in state.queue.indices) return@update state
            val updated = state.queue.toMutableList().apply { removeAt(index) }
            state.copy(queue = updated)
        }
    }

    override fun reorderQueue(fromIndex: Int, toIndex: Int) {
        scope.launch {
            if (fromIndex in _playbackState.value.queue.indices && toIndex in _playbackState.value.queue.indices) {
                exoPlayer.moveMediaItem(fromIndex, toIndex)
            }
        }
        _playbackState.update { state ->
            if (fromIndex !in state.queue.indices || toIndex !in state.queue.indices) return@update state
            val mutable = state.queue.toMutableList()
            val moved = mutable.removeAt(fromIndex)
            mutable.add(toIndex, moved)
            state.copy(queue = mutable)
        }
    }

    override fun clearQueue() {
        scope.launch { exoPlayer.clearMediaItems() }
        _playbackState.update { it.copy(queue = emptyList(), currentIndex = -1) }
    }

    override fun setGaplessEnabled(enabled: Boolean) {
        gaplessEnabled = enabled
    }

    override fun setCrossfadeDurationMs(durationMs: Int) {
        crossfadeDurationMs = durationMs.coerceIn(0, 12000)
    }

    override fun setAudioNormalizationEnabled(enabled: Boolean) {
        normalizationEnabled = enabled
        scope.launch {
            runCatching {
                val sessionId = exoPlayer.audioSessionId
                if (sessionId != C.AUDIO_SESSION_ID_UNSET) {
                    if (loudnessEnhancer == null) {
                        loudnessEnhancer = LoudnessEnhancer(sessionId)
                    }
                    loudnessEnhancer?.setTargetGain(if (enabled) 400 else 0)
                    loudnessEnhancer?.enabled = enabled
                }
            }
        }
    }

    override fun setEqualizerBands(bandsDb: List<Float>) {
        currentBandsDb = bandsDb
        scope.launch {
            runCatching {
                val sessionId = exoPlayer.audioSessionId
                if (sessionId != C.AUDIO_SESSION_ID_UNSET) {
                    if (equalizer == null) {
                        equalizer = Equalizer(0, sessionId).apply { enabled = true }
                    }
                    val eq = equalizer ?: return@runCatching
                    val numBands = eq.numberOfBands.toInt()
                    val minLevel = eq.bandLevelRange[0].toInt()
                    val maxLevel = eq.bandLevelRange[1].toInt()
                    for (i in 0 until minOf(numBands, bandsDb.size)) {
                        val millibels = (bandsDb[i] * 100f).toInt().coerceIn(minLevel, maxLevel)
                        eq.setBandLevel(i.toShort(), millibels.toShort())
                    }
                }
            }
        }
    }

    override fun release() {
        positionJob?.cancel()
        audioManager?.unregisterAudioDeviceCallback(headphoneCallback)
        runCatching { equalizer?.release() }
        runCatching { loudnessEnhancer?.release() }
        runCatching { boostEnhancer?.release() }
        scope.launch { exoPlayer.release() }
    }
}
