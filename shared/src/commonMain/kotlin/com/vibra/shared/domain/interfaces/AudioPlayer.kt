package com.vibra.shared.domain.interfaces

import com.vibra.shared.domain.model.ABLoopState
import com.vibra.shared.domain.model.PlaybackState
import com.vibra.shared.domain.model.RepeatMode
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.StateFlow

interface AudioPlayer {
    val playbackState: StateFlow<PlaybackState>

    suspend fun playSong(song: Song, queue: List<Song> = listOf(song), startIndex: Int = 0)
    suspend fun play()
    suspend fun pause()
    suspend fun togglePlayPause()
    suspend fun stop()
    suspend fun seekTo(positionMs: Long)
    suspend fun skipToNext()
    suspend fun skipToPrevious()
    suspend fun skipToIndex(index: Int)

    /**
     * Reads the exact current playback position directly from the active audio engine
     * when supported, avoiding polling delay for live LRC timestamp recording.
     */
    fun getCurrentPositionMs(): Long = playbackState.value.positionMs

    fun setVolume(volume: Float)
    fun setVolumeBoost(percent: Int)
    fun setPlaybackSpeed(speed: Float)
    fun setRepeatMode(mode: RepeatMode)
    fun setShuffleEnabled(enabled: Boolean)

    fun setABLoopPointA(positionMs: Long)
    fun setABLoopPointB(positionMs: Long)
    fun clearABLoop()
    fun updateABLoop(loopState: ABLoopState)

    fun addToQueue(song: Song)
    fun removeFromQueue(index: Int)
    fun reorderQueue(fromIndex: Int, toIndex: Int)
    fun clearQueue()

    fun setGaplessEnabled(enabled: Boolean)
    fun setCrossfadeDurationMs(durationMs: Int)
    fun setAudioNormalizationEnabled(enabled: Boolean)
    fun setEqualizerBands(bandsDb: List<Float>)
    fun release()
}
