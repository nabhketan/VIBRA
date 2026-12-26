package com.vibra.shared.visualizer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WindowsAudioVisualizer : AudioVisualizer {

    private val _frame = MutableStateFlow(VisualizerFrame())
    override val frame: StateFlow<VisualizerFrame> = _frame.asStateFlow()

    override val requiresPermission: Boolean = false

    private var isEnabled = false
    private var lowPowerMode = false
    private var lastUpdateMs = 0L

    override fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
        if (!enabled) {
            _frame.value = VisualizerFrame(isActive = false)
        }
    }

    override fun setLowPowerMode(lowPower: Boolean) {
        lowPowerMode = lowPower
    }

    /**
     * Called directly from VlcjAudioPlayer's real-time PCM audio callback with 16-bit stereo samples.
     */
    fun onPcmAudioFrame(samples: ShortArray, sampleCount: Int) {
        if (!isEnabled || sampleCount <= 0) return
        val now = System.currentTimeMillis()
        val minInterval = if (lowPowerMode) 48L else 16L
        if (now - lastUpdateMs < minInterval) return
        lastUpdateMs = now

        val fftSize = 512.coerceAtMost(Integer.highestOneBit(sampleCount))
        if (fftSize < 64) return

        val mono = FloatArray(fftSize) { i ->
            samples[i].toFloat() / 32768f
        }
        val spectrum = FftProcessor.computeSpectrum(mono, bandCount = 32)
        val (bass, mid, treble) = FftProcessor.computeBandEnergies(spectrum)

        val waveStep = (fftSize / 64).coerceAtLeast(1)
        val waveform = FloatArray(64) { i ->
            mono[(i * waveStep).coerceAtMost(mono.lastIndex)]
        }

        _frame.value = VisualizerFrame(
            magnitudes = spectrum,
            waveform = waveform,
            bassLevel = bass,
            midLevel = mid,
            trebleLevel = treble,
            isActive = true
        )
    }

    override fun release() {
        isEnabled = false
        _frame.value = VisualizerFrame(isActive = false)
    }
}
