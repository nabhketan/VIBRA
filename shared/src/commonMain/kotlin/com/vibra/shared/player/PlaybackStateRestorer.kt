@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package com.vibra.shared.player

import com.vibra.shared.domain.interfaces.AudioPlayer
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.domain.model.RepeatMode
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class PlaybackStateRestorer(
    private val audioPlayer: AudioPlayer,
    private val musicRepository: MusicRepository,
    private val themeRepository: ThemeRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var isRestored = false

    fun startObservingAndRestore() {
        scope.launch {
            restore()
            isRestored = true
            audioPlayer.playbackState
                .debounce(1500L)
                .distinctUntilChanged { old, new ->
                    old.currentSong?.id == new.currentSong?.id &&
                        old.repeatMode == new.repeatMode &&
                        old.isShuffleEnabled == new.isShuffleEnabled &&
                        old.volume == new.volume &&
                        old.playbackSpeed == new.playbackSpeed &&
                        (old.positionMs / 5000L) == (new.positionMs / 5000L) &&
                        old.queue.size == new.queue.size
                }
                .collect { state ->
                    if (!isRestored) return@collect
                    state.currentSong?.let { song ->
                        themeRepository.setSetting("last_song_id", song.id)
                        themeRepository.setSetting("last_position_ms", state.positionMs.toString())
                    }
                    themeRepository.setSetting(
                        "last_queue_ids",
                        state.queue.joinToString(",") { it.id }
                    )
                    themeRepository.setSetting("last_repeat_mode", state.repeatMode.name)
                    themeRepository.setSetting("last_shuffle", state.isShuffleEnabled.toString())
                    themeRepository.setSetting("last_volume", state.volume.toString())
                    themeRepository.setSetting("last_speed", state.playbackSpeed.toString())
                }
        }
    }

    private suspend fun restore() {
        val repeat = themeRepository.getSetting("last_repeat_mode")
            ?.let { runCatching { RepeatMode.valueOf(it) }.getOrNull() } ?: RepeatMode.OFF
        val shuffle = themeRepository.getSetting("last_shuffle")?.toBooleanStrictOrNull() ?: false
        val volume = themeRepository.getSetting("last_volume")?.toFloatOrNull() ?: 1.0f
        val speed = themeRepository.getSetting("last_speed")?.toFloatOrNull() ?: 1.0f

        audioPlayer.setRepeatMode(repeat)
        audioPlayer.setShuffleEnabled(shuffle)
        audioPlayer.setVolume(volume)
        audioPlayer.setPlaybackSpeed(speed)

        val lastSongId = themeRepository.getSetting("last_song_id") ?: return
        val lastPos = themeRepository.getSetting("last_position_ms")?.toLongOrNull() ?: 0L
        val queueIds = themeRepository.getSetting("last_queue_ids")
            ?.split(",")
            ?.filter { it.isNotBlank() }
            .orEmpty()

        val queueSongs = mutableListOf<Song>()
        for (id in queueIds) {
            musicRepository.getSongById(id)?.let { queueSongs.add(it) }
        }
        val targetSong = queueSongs.firstOrNull { it.id == lastSongId } ?: musicRepository.getSongById(lastSongId) ?: return
        if (queueSongs.isEmpty()) queueSongs.add(targetSong)
        val idx = queueSongs.indexOfFirst { it.id == targetSong.id }.coerceAtLeast(0)

        audioPlayer.playSong(targetSong, queueSongs, idx)
        audioPlayer.pause()
        if (lastPos > 0L) {
            audioPlayer.seekTo(lastPos)
        }
    }
}
