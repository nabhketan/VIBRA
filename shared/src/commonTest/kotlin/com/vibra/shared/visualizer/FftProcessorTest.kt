package com.vibra.shared.visualizer

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FftProcessorTest {

    @Test
    fun detectsLowFrequencySineWaveInLowerBands() {
        val sampleRate = 44100.0
        val n = 512
        val freq = 180.0
        val pcm = FloatArray(n) { i -> sin(2.0 * PI * freq * i / sampleRate).toFloat() }

        val spectrum = FftProcessor.computeSpectrum(pcm, bandCount = 32)
        assertEquals(32, spectrum.size)
        val (bass, _, treble) = FftProcessor.computeBandEnergies(spectrum)
        assertTrue(bass > treble, "Expected bass ($bass) > treble ($treble) for 180Hz sine wave")
    }
}
