package com.vibra.shared.ai

import com.vibra.shared.ai.analysis.AudioFeatureExtractorImpl
import com.vibra.shared.ai.analysis.DecodedPcmSegment
import com.vibra.shared.ai.analysis.DspMath
import com.vibra.shared.ai.analysis.PlatformAudioDecoder
import com.vibra.shared.ai.classification.HybridGenreClassifier
import com.vibra.shared.ai.classification.HybridMoodClassifier
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.runBlocking
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DspAndAiEnginesUnitTest {

    private val dummyDecoder = object : PlatformAudioDecoder {
        override val decoderName = "Dummy"
        override suspend fun decodeSegment(song: Song, maxDurationSec: Int) =
            Result.failure<DecodedPcmSegment>(UnsupportedOperationException("Not used"))
    }

    @Test
    fun fftDetectsExactFrequencyPeakWithoutTwiddleBug() {
        val sr = 4096
        val n = 1024
        val targetFreq = 440.0 // bin = 440 * 1024 / 4096 = 110
        val frame = FloatArray(n) { i -> sin(2.0 * PI * targetFreq * i / sr).toFloat() }
        val window = DspMath.hannWindow(n)
        val mags = DspMath.magnitudeSpectrum(frame, window)
        var peakBin = 0
        for (i in 1 until mags.size) {
            if (mags[i] > mags[peakBin]) peakBin = i
        }
        val detectedFreq = peakBin.toDouble() * sr / n
        assertTrue(kotlin.math.abs(detectedFreq - targetFreq) <= 8.0, "Expected ~440Hz, got $detectedFreq Hz")
    }

    @Test
    fun extractorMeasuresBpmEnergyAndBrightnessDeterministically() = runBlocking {
        val sr = 22_050
        val extractor = AudioFeatureExtractorImpl(dummyDecoder, targetSampleRateHz = sr)

        // Build a synthetic 120 BPM energetic bright pulsed track (16 seconds)
        val energeticPcm = synthesizePulseTrack(sr, durationSec = 16, bpm = 120.0, carrierHz = 1400.0, amplitude = 0.7f)
        // Build a synthetic 72 BPM calm soft low-frequency track (16 seconds)
        val calmPcm = synthesizePulseTrack(sr, durationSec = 16, bpm = 72.0, carrierHz = 220.0, amplitude = 0.14f)

        val f1 = extractor.computeFromPcm("e1", DecodedPcmSegment(sr, energeticPcm, 16_000L))
        val f1Repeat = extractor.computeFromPcm("e1", DecodedPcmSegment(sr, energeticPcm, 16_000L))
        val fCalm = extractor.computeFromPcm("c1", DecodedPcmSegment(sr, calmPcm, 16_000L))

        // Reproducible
        assertEquals(f1.bpm, f1Repeat.bpm)
        assertEquals(f1.energy, f1Repeat.energy)
        assertEquals(f1.spectralCentroidHz, f1Repeat.spectralCentroidHz)

        // 120 BPM signal should estimate near 120 BPM
        assertTrue(f1.bpm!! in 112f..128f, "Expected ~120 BPM, got ${f1.bpm}")
        // Energetic/bright signal > calm/dark signal
        assertTrue(f1.energy!! > fCalm.energy!!, "Expected energetic energy (${f1.energy}) > calm (${fCalm.energy})")
        assertTrue(f1.loudnessDb!! > fCalm.loudnessDb!!)
        assertTrue(f1.spectralCentroidHz!! > fCalm.spectralCentroidHz!!)
        assertEquals(12, f1.chroma.size)

        // Classifiers respond meaningfully to audio features
        val moodCls = HybridMoodClassifier()
        val genreCls = HybridGenreClassifier()
        val eSong = Song("e1", "T1", null, "A1", null, "Al1", 16000, null, null, "p1", "p1", dateAdded = 1L)
        val cSong = Song("c1", "T2", null, "A2", null, "Al2", 16000, null, null, "p2", "p2", dateAdded = 1L)

        val eMoods = moodCls.classifyMoods(eSong, f1).map { it.label }
        val cMoods = moodCls.classifyMoods(cSong, fCalm).map { it.label }
        assertTrue(
            eMoods.any { it in setOf("Energetic", "Party", "Motivational", "Happy") },
            "Unexpected energetic moods: $eMoods"
        )
        assertTrue(
            cMoods.any { it in setOf("Calm", "Relaxing", "Sad", "Melancholic", "Focus") },
            "Unexpected calm moods: $cMoods"
        )
        assertTrue(genreCls.classifyGenres(eSong, f1).isNotEmpty())
        assertTrue(genreCls.classifyGenres(cSong, fCalm).isNotEmpty())
    }

    private fun synthesizePulseTrack(
        sampleRate: Int,
        durationSec: Int,
        bpm: Double,
        carrierHz: Double,
        amplitude: Float
    ): FloatArray {
        val total = sampleRate * durationSec
        val beatInterval = (sampleRate * 60.0 / bpm)
        return FloatArray(total) { i ->
            val posInBeat = (i % beatInterval) / sampleRate
            val env = exp(-posInBeat * 14.0).toFloat()
            val sig = sin(2.0 * PI * carrierHz * i / sampleRate).toFloat() * 0.7f +
                sin(2.0 * PI * carrierHz * 1.5 * i / sampleRate).toFloat() * 0.3f
            sig * env * amplitude
        }
    }
}
