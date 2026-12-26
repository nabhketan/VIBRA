package com.vibra.shared.player

import com.vibra.shared.domain.interfaces.AudioPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SleepTimerController(
    private val audioPlayer: AudioPlayer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _remainingMs = MutableStateFlow<Long?>(null)
    val remainingMs: StateFlow<Long?> = _remainingMs.asStateFlow()

    private val _endOfTrackEnabled = MutableStateFlow(false)
    val endOfTrackEnabled: StateFlow<Boolean> = _endOfTrackEnabled.asStateFlow()

    private var timerJob: Job? = null

    fun startTimerMinutes(minutes: Int) {
        cancel()
        val totalMs = minutes * 60_000L
        _remainingMs.value = totalMs
        timerJob = scope.launch {
            var remaining = totalMs
            while (isActive && remaining > 0L) {
                delay(1000L)
                remaining -= 1000L
                _remainingMs.value = remaining.coerceAtLeast(0L)
            }
            if (isActive) {
                audioPlayer.pause()
                _remainingMs.value = null
            }
        }
    }

    fun startEndOfTrackTimer() {
        cancel()
        _endOfTrackEnabled.value = true
        val initialSongId = audioPlayer.playbackState.value.currentSong?.id
        timerJob = scope.launch {
            audioPlayer.playbackState.collect { state ->
                if (_endOfTrackEnabled.value && state.currentSong?.id != initialSongId) {
                    audioPlayer.pause()
                    _endOfTrackEnabled.value = false
                    timerJob?.cancel()
                }
            }
        }
    }

    fun cancel() {
        timerJob?.cancel()
        timerJob = null
        _remainingMs.value = null
        _endOfTrackEnabled.value = false
    }
}
