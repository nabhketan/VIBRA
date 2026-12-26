package com.vibra.shared.stats

import com.vibra.shared.domain.interfaces.AudioPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Tracks meaningful playback sessions without double-counting play/pause toggles.
 */
class ListeningSessionTracker(
    private val audioPlayer: AudioPlayer,
    private val statisticsRepository: StatisticsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var activeSongId: String? = null
    private var accumulatedMs: Long = 0L
    private var currentHistoryId: String? = null
    private var lastTickMs: Long = 0L

    fun startTracking() {
        scope.launch {
            while (isActive) {
                val state = audioPlayer.playbackState.value
                val songId = state.currentSong?.id
                val now = System.currentTimeMillis()

                if (songId != activeSongId) {
                    activeSongId = songId
                    accumulatedMs = 0L
                    currentHistoryId = null
                    lastTickMs = now
                } else if (songId != null && state.isPlaying) {
                    val delta = (now - lastTickMs).coerceIn(0L, 2000L)
                    accumulatedMs += delta
                    val minMs = statisticsRepository.getMinListenSeconds() * 1000L

                    if (currentHistoryId == null && accumulatedMs >= minMs) {
                        currentHistoryId = statisticsRepository.recordNewSession(songId, accumulatedMs)
                    } else if (currentHistoryId != null && (accumulatedMs % 5000L) < 1000L) {
                        statisticsRepository.updateSessionDuration(currentHistoryId!!, accumulatedMs)
                    }
                }
                lastTickMs = now
                delay(1000L)
            }
        }
    }
}
