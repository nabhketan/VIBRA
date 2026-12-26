package com.vibra.shared.visualizer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import com.vibra.shared.domain.interfaces.AudioPlayer
import com.vibra.shared.player.Media3AudioPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.hypot
import kotlin.math.ln

class AndroidAudioVisualizer(
    private val context: Context,
    private val audioPlayer: AudioPlayer
) : AudioVisualizer {

    private val _frame = MutableStateFlow(VisualizerFrame())
    override val frame: StateFlow<VisualizerFrame> = _frame.asStateFlow()

    override val requiresPermission: Boolean = true

    private var androidVisualizer: Visualizer? = null
    private var isEnabled = false
    private var lowPowerMode = false
    private var lastUpdateMs = 0L

    override fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
        if (!enabled) {
            release()
            _frame.value = VisualizerFrame(isActive = false)
            return
        }
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            _frame.value = VisualizerFrame(isActive = false)
            return
        }
        attachVisualizer()
    }

    override fun setLowPowerMode(lowPower: Boolean) {
        lowPowerMode = lowPower
    }

    private fun attachVisualizer() {
        val exoPlayer = (audioPlayer as? Media3AudioPlayer)?.exoPlayer ?: return
        val sessionId = exoPlayer.audioSessionId
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return

        runCatching {
            androidVisualizer?.release()
            val maxCapture = Visualizer.getCaptureSizeRange()[1].coerceAtMost(1024)
            val rate = (Visualizer.getMaxCaptureRate() / if (lowPowerMode) 2 else 1)

            androidVisualizer = Visualizer(sessionId).apply {
                captureSize = maxCapture
                setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            visualizer: Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (!isEnabled || waveform == null) return
                            val now = System.currentTimeMillis()
                            val minInterval = if (lowPowerMode) 48L else 16L
                            if (now - lastUpdateMs < minInterval) return
                            lastUpdateMs = now

                            val step = (waveform.size / 64).coerceAtLeast(1)
                            val waveFloats = FloatArray(64) { i ->
                                val b = waveform[(i * step).coerceAtMost(waveform.lastIndex)].toInt() and 0xFF
                                (b - 128) / 128f
                            }
                            _frame.value = _frame.value.copy(waveform = waveFloats, isActive = true)
                        }

                        override fun onFftDataCapture(
                            visualizer: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (!isEnabled || fft == null || fft.size < 4) return
                            val bandCount = 32
                            val magnitudes = FloatArray(bandCount)
                            val halfBins = fft.size / 2
                            for (b in 0 until bandCount) {
                                val binIdx = ((b + 1).toFloat() / bandCount * (halfBins - 1)).toInt()
                                    .coerceIn(1, halfBins - 1)
                                val re = fft[binIdx * 2].toFloat()
                                val im = fft[binIdx * 2 + 1].toFloat()
                                val mag = hypot(re, im) / 128f
                                magnitudes[b] = (ln(1f + mag * 14f) / 3.0f).coerceIn(0f, 1f)
                            }
                            val (bass, mid, treble) = FftProcessor.computeBandEnergies(magnitudes)
                            _frame.value = _frame.value.copy(
                                magnitudes = magnitudes,
                                bassLevel = bass,
                                midLevel = mid,
                                trebleLevel = treble,
                                isActive = true
                            )
                        }
                    },
                    rate,
                    true,
                    true
                )
                enabled = true
            }
        }
    }

    override fun release() {
        runCatching { androidVisualizer?.release() }
        androidVisualizer = null
    }
}
