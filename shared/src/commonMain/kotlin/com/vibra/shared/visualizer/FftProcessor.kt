package com.vibra.shared.visualizer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

object FftProcessor {

    /**
     * Computes a normalized [bandCount]-bin logarithmic magnitude spectrum in [0f, 1f]
     * from a mono PCM float buffer (length must be a power of 2, e.g. 512 or 1024).
     */
    fun computeSpectrum(pcmSamples: FloatArray, bandCount: Int = 32): FloatArray {
        val n = Integer.highestOneBit(pcmSamples.size).coerceAtLeast(64)
        val real = FloatArray(n)
        val imag = FloatArray(n)

        // Apply Hann window to reduce spectral leakage
        for (i in 0 until n) {
            val window = 0.5f * (1f - cos(2.0 * PI * i / (n - 1)).toFloat())
            real[i] = pcmSamples[i] * window
        }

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

        // Cooley-Tukey iterative FFT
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
                    val tr = wr * real[oddIdx] - wi * imag[oddIdx]
                    val ti = wr * imag[oddIdx] + wi * real[evenIdx]
                    val oddReal = real[evenIdx] - tr
                    val oddImag = imag[evenIdx] - ti
                    real[evenIdx] += tr
                    imag[evenIdx] += ti
                    real[oddIdx] = oddReal
                    imag[oddIdx] = oddImag
                }
            }
            size = size shl 1
        }

        val halfN = n / 2
        val rawMags = FloatArray(halfN)
        for (i in 0 until halfN) {
            rawMags[i] = sqrt(real[i] * real[i] + imag[i] * imag[i]) / (n / 2f)
        }

        // Map bins logarithmically into [bandCount] bands
        val bands = FloatArray(bandCount)
        val minBin = 1f
        val maxBin = (halfN - 1).toFloat().coerceAtLeast(2f)
        for (b in 0 until bandCount) {
            val startBin = (minBin * Math.pow((maxBin / minBin).toDouble(), b.toDouble() / bandCount)).toInt()
                .coerceIn(1, halfN - 1)
            val endBin = (minBin * Math.pow((maxBin / minBin).toDouble(), (b + 1).toDouble() / bandCount)).toInt()
                .coerceIn(startBin, halfN - 1)
            var sum = 0f
            var count = 0
            for (k in startBin..endBin) {
                sum += rawMags[k]
                count++
            }
            val avg = if (count > 0) sum / count else 0f
            // Compress dynamic range with log1p for smooth visual response
            bands[b] = (ln(1f + avg * 18f) / 3.2f).coerceIn(0f, 1f)
        }
        return bands
    }

    fun computeBandEnergies(spectrum: FloatArray): Triple<Float, Float, Float> {
        if (spectrum.isEmpty()) return Triple(0f, 0f, 0f)
        val third = (spectrum.size / 3).coerceAtLeast(1)
        val bass = spectrum.slice(0 until third).average().toFloat()
        val mid = spectrum.slice(third until (third * 2).coerceAtMost(spectrum.size)).average().toFloat()
        val treble = spectrum.slice((third * 2).coerceAtMost(spectrum.size) until spectrum.size).average().toFloat()
        return Triple(bass, mid, treble)
    }
}
