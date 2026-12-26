package com.vibra.shared.visualizer

import kotlinx.coroutines.flow.StateFlow

data class VisualizerFrame(
    val magnitudes: FloatArray = FloatArray(32),
    val waveform: FloatArray = FloatArray(64),
    val bassLevel: Float = 0f,
    val midLevel: Float = 0f,
    val trebleLevel: Float = 0f,
    val isActive: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VisualizerFrame) return false
        return isActive == other.isActive &&
            bassLevel == other.bassLevel &&
            magnitudes.contentEquals(other.magnitudes) &&
            waveform.contentEquals(other.waveform)
    }

    override fun hashCode(): Int {
        var result = magnitudes.contentHashCode()
        result = 31 * result + waveform.contentHashCode()
        result = 31 * result + isActive.hashCode()
        return result
    }
}

interface AudioVisualizer {
    val frame: StateFlow<VisualizerFrame>
    val requiresPermission: Boolean

    fun setEnabled(enabled: Boolean)
    fun setLowPowerMode(lowPower: Boolean)
    fun release()
}
