package com.vibra.shared.player

import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.vibra.shared.domain.interfaces.AudioPlayer
import com.vibra.shared.domain.model.ABLoopState
import com.vibra.shared.domain.model.PlaybackState
import com.vibra.shared.domain.model.RepeatMode
import com.vibra.shared.domain.model.Song
import com.vibra.shared.visualizer.WindowsAudioVisualizer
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
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.Equalizer
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.base.callback.AudioCallbackAdapter
import uk.co.caprica.vlcj.player.component.AudioPlayerComponent
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

class VlcjAudioPlayer(
    private val audioVisualizer: WindowsAudioVisualizer
) : AudioPlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _playbackState = MutableStateFlow(PlaybackState())
    override val playbackState: StateFlow<PlaybackState> = _playbackState.asStateFlow()

    private var audioPlayerComponent: AudioPlayerComponent? = null
    private var mediaPlayer: MediaPlayer? = null
    private var positionJob: Job? = null
    private var vlcEqualizer: Equalizer? = null
    private var crossfadeDurationMs: Int = 0
    private var gaplessEnabled: Boolean = true
    private var isCrossfading: Boolean = false
    private var sourceDataLine: SourceDataLine? = null
    private var currentVolume: Float = 1.0f
    private var boostMultiplier: Float = 1.0f
    private var fadeFactor: Float = 1.0f

    init {
        initVlc()
    }

    private fun initVlc() {
        runCatching {
            val vlcPaths = listOf(
                "C:\\Program Files\\VideoLAN\\VLC",
                "C:\\Program Files (x86)\\VideoLAN\\VLC"
            )
            vlcPaths.firstOrNull { File(it, "libvlc.dll").exists() }?.let { path ->
                NativeLibrary.addSearchPath("libvlc", path)
            }
            val component = AudioPlayerComponent()
            audioPlayerComponent = component
            mediaPlayer = component.mediaPlayer().apply {
                val sampleRate = 44100
                val channels = 2
                val audioFormat = AudioFormat(sampleRate.toFloat(), 16, channels, true, false)
                runCatching {
                    val line = AudioSystem.getSourceDataLine(audioFormat)
                    line.open(audioFormat, 8192)
                    line.start()
                    sourceDataLine = line
                    audio().callback("S16N", sampleRate, channels, object : AudioCallbackAdapter() {
                        override fun play(mediaPlayer: MediaPlayer?, samples: Pointer?, sampleCount: Int, pts: Long) {
                            if (samples == null || sampleCount <= 0) return
                            val totalShorts = sampleCount * channels
                            val bytes = samples.getByteArray(0, totalShorts * 2)
                            val shortBuf = ShortArray(sampleCount)
                            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                            val vol = currentVolume * boostMultiplier * fadeFactor
                            val outBytes = ByteArray(bytes.size)
                            val outBb = ByteBuffer.wrap(outBytes).order(ByteOrder.LITTLE_ENDIAN)
                            for (i in 0 until totalShorts) {
                                val raw = bb.getShort().toFloat() / 32768f
                                val gained = raw * vol
                                // Soft-clipping tanh limiter above 100% to prevent harsh digital distortion
                                val limited = if (boostMultiplier > 1.01f) {
                                    kotlin.math.tanh(gained.toDouble()).toFloat()
                                } else {
                                    gained.coerceIn(-1f, 1f)
                                }
                                val s = (limited * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                                outBb.putShort(s)
                                if (i % channels == 0 && (i / channels) < sampleCount) {
                                    shortBuf[i / channels] = s
                                }
                            }
                            audioVisualizer.onPcmAudioFrame(shortBuf, sampleCount)
                            sourceDataLine?.write(outBytes, 0, outBytes.size)
                        }

                        override fun flush(mediaPlayer: MediaPlayer?, pts: Long) {
                            sourceDataLine?.flush()
                        }

                        override fun drain(mediaPlayer: MediaPlayer?) {
                            sourceDataLine?.drain()
                        }
                    }, false)
                }
                events().addMediaPlayerEventListener(object : MediaPlayerEventAdapter() {
                    override fun playing(mediaPlayer: MediaPlayer) {
                        _playbackState.update { it.copy(isPlaying = true, isBuffering = false, error = null) }
                    }

                    override fun paused(mediaPlayer: MediaPlayer) {
                        _playbackState.update { it.copy(isPlaying = false) }
                    }

                    override fun stopped(mediaPlayer: MediaPlayer) {
                        _playbackState.update { it.copy(isPlaying = false, positionMs = 0L) }
                    }

                    override fun finished(mediaPlayer: MediaPlayer) {
                        scope.launch { handleTrackFinished() }
                    }

                    override fun error(mediaPlayer: MediaPlayer) {
                        _playbackState.update {
                            it.copy(isPlaying = false, isBuffering = false, error = "Playback error occurred")
                        }
                    }

                    override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
                        if (newLength > 0) {
                            _playbackState.update { it.copy(durationMs = newLength) }
                        }
                    }
                })
            }
            startPositionPolling()
        }.onFailure { err ->
            _playbackState.update { it.copy(error = "LibVLC initialization failed: ${err.message}") }
        }
    }

    private fun startPositionPolling() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (isActive) {
                val mp = mediaPlayer
                if (mp != null && _playbackState.value.isPlaying) {
                    val time = mp.status().time()
                    val length = mp.status().length()
                    val loop = _playbackState.value.abLoop
                    if (loop.isActive && loop.pointAMs != null && loop.pointBMs != null && time >= loop.pointBMs) {
                        mp.controls().setTime(loop.pointAMs)
                    } else {
                        _playbackState.update {
                            it.copy(
                                positionMs = time.coerceAtLeast(0L),
                                durationMs = if (length > 0) length else it.durationMs
                            )
                        }
                        if (crossfadeDurationMs >= 1000 && length > crossfadeDurationMs * 2L && !isCrossfading) {
                            val remaining = length - time
                            if (remaining in 100L..crossfadeDurationMs.toLong() && _playbackState.value.queue.size > 1) {
                                isCrossfading = true
                                scope.launch {
                                    val steps = 15
                                    val stepMs = (crossfadeDurationMs / 2L / steps).coerceAtLeast(30L)
                                    for (s in steps downTo 1) {
                                        fadeFactor = s.toFloat() / steps
                                        delay(stepMs)
                                    }
                                    skipToNext()
                                    for (s in 1..steps) {
                                        fadeFactor = s.toFloat() / steps
                                        delay(stepMs)
                                    }
                                    fadeFactor = 1.0f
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

    private suspend fun handleTrackFinished() {
        val state = _playbackState.value
        when (state.repeatMode) {
            RepeatMode.ONE -> {
                state.currentSong?.let { playSong(it, state.queue, state.currentIndex) }
            }
            RepeatMode.ALL -> {
                if (state.queue.isNotEmpty()) {
                    val nextIndex = (state.currentIndex + 1) % state.queue.size
                    playSong(state.queue[nextIndex], state.queue, nextIndex)
                }
            }
            RepeatMode.OFF -> {
                if (state.currentIndex + 1 < state.queue.size) {
                    val nextIndex = state.currentIndex + 1
                    playSong(state.queue[nextIndex], state.queue, nextIndex)
                } else {
                    _playbackState.update { it.copy(isPlaying = false, positionMs = 0L) }
                }
            }
        }
    }

    override suspend fun playSong(song: Song, queue: List<Song>, startIndex: Int) {
        val target = song.streamUrl ?: song.filePath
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
        val mp = mediaPlayer
        if (mp == null) {
            _playbackState.update { it.copy(isBuffering = false, error = "LibVLC is not initialized") }
            return
        }
        mp.media().play(target)
        mp.audio().setVolume((_playbackState.value.volume * 100).toInt())
        mp.controls().setRate(_playbackState.value.playbackSpeed)
    }

    override suspend fun play() {
        mediaPlayer?.controls()?.play()
    }

    override suspend fun pause() {
        mediaPlayer?.controls()?.pause()
    }

    override suspend fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (_playbackState.value.isPlaying) {
            mp.controls().pause()
        } else {
            mp.controls().play()
        }
    }

    override suspend fun stop() {
        mediaPlayer?.controls()?.stop()
    }

    override suspend fun seekTo(positionMs: Long) {
        mediaPlayer?.controls()?.setTime(positionMs)
        _playbackState.update { it.copy(positionMs = positionMs) }
    }

    override fun getCurrentPositionMs(): Long {
        return runCatching { mediaPlayer?.status()?.time() }
            .getOrNull()
            ?.takeIf { it >= 0L }
            ?: _playbackState.value.positionMs
    }

    override suspend fun skipToNext() {
        val state = _playbackState.value
        if (state.queue.isEmpty()) return
        val nextIndex = if (state.isShuffleEnabled && state.queue.size > 1) {
            (state.queue.indices - state.currentIndex).random()
        } else {
            (state.currentIndex + 1) % state.queue.size
        }
        playSong(state.queue[nextIndex], state.queue, nextIndex)
    }

    override suspend fun skipToPrevious() {
        val state = _playbackState.value
        if (state.queue.isEmpty()) return
        if (state.positionMs > 3000L) {
            seekTo(0L)
            return
        }
        val prevIndex = if (state.currentIndex - 1 < 0) state.queue.lastIndex else state.currentIndex - 1
        playSong(state.queue[prevIndex], state.queue, prevIndex)
    }

    override suspend fun skipToIndex(index: Int) {
        val state = _playbackState.value
        if (index in state.queue.indices) {
            playSong(state.queue[index], state.queue, index)
        }
    }

    override fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        currentVolume = clamped
        mediaPlayer?.audio()?.setVolume((clamped * 100).toInt())
        _playbackState.update { it.copy(volume = clamped) }
    }

    override fun setVolumeBoost(percent: Int) {
        val clamped = percent.coerceIn(100, 600)
        boostMultiplier = clamped / 100f
        _playbackState.update { it.copy(volumeBoostPercent = clamped) }
    }

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        mediaPlayer?.controls()?.setRate(clamped)
        _playbackState.update { it.copy(playbackSpeed = clamped) }
    }

    override fun setRepeatMode(mode: RepeatMode) {
        _playbackState.update { it.copy(repeatMode = mode) }
    }

    override fun setShuffleEnabled(enabled: Boolean) {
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
        _playbackState.update { it.copy(queue = it.queue + song) }
    }

    override fun removeFromQueue(index: Int) {
        _playbackState.update { state ->
            if (index !in state.queue.indices) return@update state
            val updated = state.queue.toMutableList().apply { removeAt(index) }
            val newIndex = when {
                updated.isEmpty() -> -1
                index < state.currentIndex -> state.currentIndex - 1
                index == state.currentIndex -> state.currentIndex.coerceAtMost(updated.lastIndex)
                else -> state.currentIndex
            }
            state.copy(queue = updated, currentIndex = newIndex)
        }
    }

    override fun reorderQueue(fromIndex: Int, toIndex: Int) {
        _playbackState.update { state ->
            if (fromIndex !in state.queue.indices || toIndex !in state.queue.indices) return@update state
            val mutable = state.queue.toMutableList()
            val moved = mutable.removeAt(fromIndex)
            mutable.add(toIndex, moved)
            val newCurrentIndex = when (state.currentIndex) {
                fromIndex -> toIndex
                in (minOf(fromIndex, toIndex)..maxOf(fromIndex, toIndex)) -> {
                    if (fromIndex < toIndex) state.currentIndex - 1 else state.currentIndex + 1
                }
                else -> state.currentIndex
            }
            state.copy(queue = mutable, currentIndex = newCurrentIndex)
        }
    }

    override fun clearQueue() {
        _playbackState.update { it.copy(queue = emptyList(), currentIndex = -1) }
    }

    override fun setGaplessEnabled(enabled: Boolean) {
        gaplessEnabled = enabled
    }

    override fun setCrossfadeDurationMs(durationMs: Int) {
        crossfadeDurationMs = durationMs.coerceIn(0, 12000)
    }

    override fun setAudioNormalizationEnabled(enabled: Boolean) {
        // LibVLC ReplayGain normalization is controlled via --audio-replay-gain-mode at factory init;
        // adjust preamp gently when enabled
        vlcEqualizer?.let { eq ->
            eq.setPreamp(if (enabled) 3.0f else 0.0f)
            mediaPlayer?.audio()?.setEqualizer(eq)
        }
    }

    override fun setEqualizerBands(bandsDb: List<Float>) {
        val component = audioPlayerComponent ?: return
        val mp = mediaPlayer ?: return
        runCatching {
            val eq = vlcEqualizer ?: component.mediaPlayerFactory().equalizer().newEqualizer().also {
                vlcEqualizer = it
            }
            // Map 5 UI bands (60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz) across LibVLC's 10 bands
            val bandMapping = listOf(0, 0, 1, 1, 2, 2, 3, 3, 4, 4)
            for (vlcBand in 0 until 10) {
                val srcIdx = bandMapping[vlcBand]
                val db = bandsDb.getOrElse(srcIdx) { 0f }.coerceIn(-12f, 12f)
                eq.setAmp(vlcBand, db)
            }
            mp.audio().setEqualizer(eq)
        }
    }

    override fun release() {
        positionJob?.cancel()
        audioVisualizer.release()
        runCatching {
            sourceDataLine?.stop()
            sourceDataLine?.close()
        }
        sourceDataLine = null
        audioPlayerComponent?.release()
        audioPlayerComponent = null
        mediaPlayer = null
    }
}
