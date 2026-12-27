package com.vibra.shared.ai.analysis

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Verified pure Kotlin Multiplatform DSP math primitives.
 * Uses only kotlin.math (no JVM-only java.lang.Math calls).
 */
object DspMath {

    fun hannWindow(size: Int): FloatArray {
        if (size <= 1) return FloatArray(size) { 1f }
        return FloatArray(size) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (size - 1)))).toFloat()
        }
    }

    /**
     * In-place iterative radix-2 Cooley-Tukey FFT.
     * [real] and [imag] must have equal power-of-two length.
     */
    fun fftInPlace(real: FloatArray, imag: FloatArray) {
        val n = real.size
        require(n > 0 && (n and (n - 1)) == 0) { "FFT size must be a power of 2, got $n" }
        require(imag.size == n) { "real and imag arrays must have the same length" }

        // Bit-reversal permutation
        var j = 0
        for (i in 0 until n) {
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
            var m = n shr 1
            while (m >= 1 && j >= m) {
                j -= m
                m = m shr 1
            }
            j += m
        }

        // Butterfly stages (note: imag twiddle uses real[oddIdx], NOT real[evenIdx])
        var size = 2
        while (size <= n) {
            val half = size shr 1
            val angleStep = -2.0 * PI / size
            for (start in 0 until n step size) {
                for (k in 0 until half) {
                    val angle = k * angleStep
                    val wr = cos(angle).toFloat()
                    val wi = sin(angle).toFloat()
                    val evenIdx = start + k
                    val oddIdx = evenIdx + half
                    val or = real[oddIdx]
                    val oi = imag[oddIdx]
                    val tr = wr * or - wi * oi
                    val ti = wr * oi + wi * or
                    real[oddIdx] = real[evenIdx] - tr
                    imag[oddIdx] = imag[evenIdx] - ti
                    real[evenIdx] += tr
                    imag[evenIdx] += ti
                }
            }
            size = size shl 1
        }
    }

    /**
     * Returns single-sided magnitude spectrum (length = fftSize / 2 + 1).
     */
    fun magnitudeSpectrum(frame: FloatArray, window: FloatArray): FloatArray {
        val n = frame.size
        val real = FloatArray(n) { frame[it] * window[it] }
        val imag = FloatArray(n)
        fftInPlace(real, imag)
        val bins = n / 2 + 1
        val mags = FloatArray(bins)
        val scale = 2.0f / n.toFloat()
        for (i in 0 until bins) {
            mags[i] = sqrt(real[i] * real[i] + imag[i] * imag[i]) * scale
        }
        return mags
    }

    /**
     * Maps frequency (Hz) to pitch class index [0..11] (0 = C, 1 = C#, ..., 11 = B).
     */
    fun freqToPitchClass(freqHz: Double): Int {
        val midi = 69.0 + 12.0 * (ln(freqHz / 440.0) / ln(2.0))
        val rounded = kotlin.math.round(midi).toInt()
        return ((rounded % 12) + 12) % 12
    }

    fun l2Normalize(values: FloatArray): FloatArray {
        var sumSq = 0.0
        for (v in values) sumSq += v * v
        val norm = sqrt(sumSq).toFloat()
        if (norm <= 1e-8f) return FloatArray(values.size)
        return FloatArray(values.size) { values[it] / norm }
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return 0f
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        if (denom <= 1e-8) return 0f
        return (dot / denom).toFloat().coerceIn(0f, 1f)
    }

    fun dbFromRms(rms: Double): Float {
        if (rms <= 1e-6) return -60f
        return (20.0 * ln(rms) / ln(10.0)).toFloat().coerceIn(-60f, 0f)
    }

    /**
     * Smooth octave-aware weighting around typical pop/workout/chill tempos (90-145 BPM)
     * to reduce half-time / double-time ambiguity in onset autocorrelation.
     */
    fun tempoPriorWeight(bpm: Float): Float {
        val center = 108.0
        val sigma = 40.0
        val z = (bpm - center) / sigma
        return 0.60f + 0.40f * kotlin.math.exp(-0.5 * z * z).toFloat()
    }

    /**
     * Resamples mono audio using linear interpolation when decoder sample rate differs.
     */
    fun downsampleLinear(samples: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (srcRate == dstRate || samples.isEmpty()) return samples
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val outLen = (samples.size / ratio).toInt().coerceAtLeast(1)
        return FloatArray(outLen) { i ->
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, samples.lastIndex)
            val idx1 = (idx0 + 1).coerceIn(0, samples.lastIndex)
            val frac = (srcPos - idx0).toFloat()
            samples[idx0] * (1f - frac) + samples[idx1] * frac
        }
    }

    fun power10(x: Double): Double = 10.0.pow(x)
}
