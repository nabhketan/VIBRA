package com.vibra.shared.ai.analysis

import com.vibra.shared.ai.models.AnalysisStatus
import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.datetime.Clock
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Real DSP-based audio feature extractor operating on decoded mono PCM segments.
 * Never fabricates random features; returns Result.failure when a track cannot be decoded.
 *
 * Clearly labeled estimates:
 * - acousticness, instrumentalness, danceability are deterministic DSP heuristics computed
 *   from measured spectral/rhythm/chroma features (not neural network embeddings).
 */
class AudioFeatureExtractorImpl(
    private val decoder: PlatformAudioDecoder,
    private val targetSampleRateHz: Int = 22_050,
    private val frameSize: Int = 1024,
    private val hopSize: Int = 512,
    private val maxSegmentSec: Int = 45
) : AudioFeatureExtractor {

    override val extractorVersion: String = EXTRACTOR_VERSION

    override suspend fun extractFeatures(song: Song): Result<AudioFeatures> {
        if (song.sourceType != SourceType.LOCAL) {
            return Result.failure(UnsupportedOperationException("Offline DSP extraction applies to local files only"))
        }
        val segment = decoder.decodeSegment(song, maxSegmentSec).getOrElse { return Result.failure(it) }
        return runCatching { computeFromPcm(song.id, segment) }
    }

    fun computeFromPcm(songId: String, segment: DecodedPcmSegment): AudioFeatures {
        val rawSamples = segment.samples
        require(rawSamples.size >= frameSize * 4) {
            "Audio segment too short for feature extraction (${rawSamples.size} samples)"
        }
        val samples = if (segment.sampleRateHz != targetSampleRateHz && segment.sampleRateHz > targetSampleRateHz) {
            DspMath.downsampleLinear(rawSamples, segment.sampleRateHz, targetSampleRateHz)
        } else {
            rawSamples
        }
        val sr = if (segment.sampleRateHz > targetSampleRateHz) targetSampleRateHz else segment.sampleRateHz
        val effectiveFrameSize = frameSize
        val effectiveHop = hopSize
        val window = DspMath.hannWindow(effectiveFrameSize)
        val numFrames = ((samples.size - effectiveFrameSize) / effectiveHop) + 1
        require(numFrames >= 8) { "Insufficient FFT frames ($numFrames)" }

        val frameBuffer = FloatArray(effectiveFrameSize)
        val bins = effectiveFrameSize / 2 + 1
        val freqPerBin = sr.toDouble() / effectiveFrameSize.toDouble()
        val prevMags = FloatArray(bins)

        var rmsSum = 0.0
        var rmsSqSum = 0.0
        var zcrSum = 0.0
        var centroidSum = 0.0
        var rolloffSum = 0.0
        var bandwidthSum = 0.0
        var highFreqEnergySum = 0.0
        var totalEnergySum = 0.0
        var vocalBandEnergySum = 0.0
        var vocalBandEnergies = DoubleArray(numFrames)
        var spectralFrames = 0
        val chromaAccum = DoubleArray(12)
        val onsetEnvelope = FloatArray(numFrames)
        val flatnesses = mutableListOf<Double>()

        // Precompute pitch-class mapping for bins in 65 Hz .. 2000 Hz
        val binPitchClass = IntArray(bins) { b ->
            val f = b * freqPerBin
            if (f in 65.0..2000.0) DspMath.freqToPitchClass(f) else -1
        }

        for (f in 0 until numFrames) {
            val offset = f * effectiveHop
            var frameSq = 0.0
            var zeroCrossings = 0
            for (i in 0 until effectiveFrameSize) {
                val s = samples[offset + i]
                frameBuffer[i] = s
                frameSq += s * s
                if (i > 0) {
                    val prev = samples[offset + i - 1]
                    if ((s >= 0f && prev < 0f) || (s < 0f && prev >= 0f)) {
                        zeroCrossings++
                    }
                }
            }
            val rms = sqrt(frameSq / effectiveFrameSize.toDouble())
            rmsSum += rms
            rmsSqSum += rms * rms
            zcrSum += zeroCrossings.toDouble() / (effectiveFrameSize - 1).toDouble()

            val mags = DspMath.magnitudeSpectrum(frameBuffer, window)

            var magSum = 0.0
            var weightedFreqSum = 0.0
            var flux = 0.0
            var frameHighEnergy = 0.0
            var frameVocalEnergy = 0.0
            var logMagSum = 0.0
            var nonZeroBins = 0

            for (b in 1 until bins) {
                val m = mags[b].toDouble()
                val freq = b * freqPerBin
                magSum += m
                weightedFreqSum += freq * m

                val diff = m - prevMags[b].toDouble()
                if (diff > 0.0) flux += diff
                prevMags[b] = mags[b]

                val power = m * m
                if (freq >= 3000.0) frameHighEnergy += power
                if (freq in 300.0..3400.0) frameVocalEnergy += power

                val pc = binPitchClass[b]
                if (pc >= 0 && m > 1e-5) {
                    chromaAccum[pc] += power
                }
                if (m > 1e-6 && freq in 100.0..8000.0) {
                    logMagSum += ln(m)
                    nonZeroBins++
                }
            }
            onsetEnvelope[f] = flux.toFloat()
            vocalBandEnergies[f] = frameVocalEnergy

            if (magSum > 1e-5) {
                val centroid = weightedFreqSum / magSum
                centroidSum += centroid

                var bwAccum = 0.0
                var cumMag = 0.0
                val rolloffTarget = 0.85 * magSum
                var rolloff = (sr / 2.0)
                var foundRolloff = false
                for (b in 1 until bins) {
                    val m = mags[b].toDouble()
                    val freq = b * freqPerBin
                    val d = freq - centroid
                    bwAccum += m * d * d
                    cumMag += m
                    if (!foundRolloff && cumMag >= rolloffTarget) {
                        rolloff = freq
                        foundRolloff = true
                    }
                }
                rolloffSum += rolloff
                bandwidthSum += sqrt(bwAccum / magSum)
                highFreqEnergySum += frameHighEnergy
                totalEnergySum += frameVocalEnergy + frameHighEnergy + 1e-9
                vocalBandEnergySum += frameVocalEnergy
                spectralFrames++

                if (nonZeroBins > 8) {
                    val geoMean = exp(logMagSum / nonZeroBins)
                    val arithMean = magSum / (bins - 1)
                    if (arithMean > 1e-6) {
                        flatnesses += (geoMean / arithMean).coerceIn(0.0, 1.0)
                    }
                }
            }
        }

        val meanRms = rmsSum / numFrames.toDouble()
        val rmsVar = max(0.0, (rmsSqSum / numFrames.toDouble()) - meanRms * meanRms)
        val rmsStd = sqrt(rmsVar)
        val loudnessDb = DspMath.dbFromRms(meanRms)
        val meanZcr = (zcrSum / numFrames.toDouble()).toFloat().coerceIn(0f, 1f)
        val meanCentroidHz = if (spectralFrames > 0) (centroidSum / spectralFrames).toFloat() else 0f
        val meanRolloffHz = if (spectralFrames > 0) (rolloffSum / spectralFrames).toFloat() else 0f
        val meanBandwidthHz = if (spectralFrames > 0) (bandwidthSum / spectralFrames).toFloat() else 0f
        val meanFlatness = if (flatnesses.isNotEmpty()) flatnesses.average() else 0.25

        // Compute normalized onset strength & tempo via autocorrelation (60..190 BPM)
        val tempoResult = estimateTempo(onsetEnvelope, sr, effectiveHop)

        // Normalize energy perceptually across real mastered music dynamic range (-22 dBFS .. -9 dBFS)
        // combined with RMS, spectral brightness, and rhythmic drive so loud modern tracks don't saturate at 0.9+
        val loudnessNorm = ((loudnessDb + 22f) / 13f).coerceIn(0f, 1f)
        val rmsNorm = ((meanRms - 0.06) / 0.28).toFloat().coerceIn(0f, 1f)
        val brightNorm = ((meanCentroidHz - 1000f) / 2600f).coerceIn(0f, 1f)
        val energy = (
            0.38f * loudnessNorm +
                0.28f * rmsNorm +
                0.20f * tempoResult.rhythmStrength +
                0.14f * brightNorm
            ).coerceIn(0f, 1f)

        // Normalize 12-bin chroma vector
        val chromaNorm = DspMath.l2Normalize(FloatArray(12) { chromaAccum[it].toFloat() })

        // Heuristic DSP-based estimates (documented explicitly in AI_MODEL_DOCUMENTATION.md)
        val highFreqRatio = (highFreqEnergySum / (totalEnergySum + 1e-9)).toFloat().coerceIn(0f, 1f)
        val vocalModulation = computeNormalizedCoeffVar(vocalBandEnergies)

        // Acousticness: warmer centroid, lower rolloff, softer loudness/energy, lower spectral flatness
        val lowCentroidScore = (1f - (meanCentroidHz - 700f) / 3000f).coerceIn(0f, 1f)
        val lowRolloffScore = (1f - (meanRolloffHz - 1800f) / 6000f).coerceIn(0f, 1f)
        val lowZcrScore = (1f - meanZcr / 0.18f).coerceIn(0f, 1f)
        val lowFlatnessScore = (1f - meanFlatness.toFloat() / 0.35f).coerceIn(0f, 1f)
        val acousticness = (
            0.35f * lowCentroidScore +
                0.25f * lowRolloffScore +
                0.20f * lowZcrScore +
                0.20f * lowFlatnessScore
            ).coerceIn(0f, 1f)

        // Instrumentalness estimate: steady vocal-band variance + strong tonal chroma concentration
        val chromaPeakRatio = if (chromaNorm.isNotEmpty()) {
            val sorted = chromaNorm.sortedDescending()
            (sorted.take(4).sum() / (chromaNorm.sum() + 1e-6f)).coerceIn(0f, 1f)
        } else 0f
        val lowVocalModScore = (1f - vocalModulation / 1.4f).coerceIn(0f, 1f)
        val instrumentalness = (
            0.45f * lowVocalModScore +
                0.35f * chromaPeakRatio +
                0.20f * (1f - energy * 0.5f).coerceIn(0f, 1f)
            ).coerceIn(0f, 1f)

        // Danceability estimate: strong steady beat + groove tempo (90..135 BPM) + moderate-high energy
        val bpmDanceFit = kotlin.math.exp(-0.5 * ((tempoResult.bpm - 116.0) / 28.0) * ((tempoResult.bpm - 116.0) / 28.0)).toFloat()
        val danceability = (
            0.40f * tempoResult.rhythmStrength +
                0.30f * tempoResult.confidence +
                0.20f * bpmDanceFit +
                0.10f * (1f - (rmsStd / (meanRms + 1e-6)).toFloat().coerceIn(0f, 1f))
            ).coerceIn(0f, 1f)

        val now = Clock.System.now().toEpochMilliseconds()
        return AudioFeatures(
            songId = songId,
            bpm = tempoResult.bpm,
            tempoConfidence = tempoResult.confidence,
            energy = energy,
            loudnessDb = loudnessDb,
            spectralCentroidHz = meanCentroidHz,
            spectralRolloffHz = meanRolloffHz,
            zeroCrossingRate = meanZcr,
            spectralBandwidthHz = meanBandwidthHz,
            rhythmStrength = tempoResult.rhythmStrength,
            chroma = chromaNorm.toList(),
            instrumentalness = instrumentalness,
            danceability = danceability,
            acousticness = acousticness,
            analyzedDurationMs = segment.durationMs,
            sampleRateHz = sr,
            analysisVersion = extractorVersion,
            status = AnalysisStatus.COMPLETED,
            errorMessage = null,
            updatedAt = now
        )
    }

    private data class TempoEstimate(
        val bpm: Float,
        val confidence: Float,
        val rhythmStrength: Float
    )

    private fun estimateTempo(onsetEnv: FloatArray, sampleRate: Int, hopSize: Int): TempoEstimate {
        if (onsetEnv.size < 32) return TempoEstimate(120f, 0f, 0f)

        // Half-wave rectified first-order difference + subtract local moving mean
        val smoothed = FloatArray(onsetEnv.size)
        for (i in onsetEnv.indices) {
            val start = (i - 8).coerceAtLeast(0)
            val end = (i + 8).coerceAtMost(onsetEnv.lastIndex)
            var sum = 0f
            for (k in start..end) sum += onsetEnv[k]
            val localMean = sum / (end - start + 1)
            smoothed[i] = max(0f, onsetEnv[i] - localMean)
        }

        // Normalize onset envelope
        var mean = 0.0
        for (v in smoothed) mean += v
        mean /= smoothed.size
        var varSum = 0.0
        for (v in smoothed) {
            val d = v - mean
            varSum += d * d
        }
        val std = sqrt(varSum / smoothed.size).coerceAtLeast(1e-6)
        val norm = FloatArray(smoothed.size) { ((smoothed[it] - mean) / std).toFloat() }

        val framesPerSec = sampleRate.toDouble() / hopSize.toDouble()
        val minBpm = 60.0
        val maxBpm = 190.0
        val minLag = (60.0 * framesPerSec / maxBpm).toInt().coerceAtLeast(2)
        val maxLag = (60.0 * framesPerSec / minBpm).toInt().coerceAtMost(norm.size / 2)
        if (maxLag <= minLag) return TempoEstimate(120f, 0f, 0f)

        val ac = DoubleArray(maxLag + 1)
        var sumAc = 0.0
        var countAc = 0

        for (lag in minLag..maxLag) {
            var corr = 0.0
            val count = norm.size - lag
            for (i in 0 until count) {
                corr += norm[i] * norm[i + lag]
            }
            val valNorm = corr / count.toDouble()
            ac[lag] = valNorm
            if (valNorm > 0.0) {
                sumAc += valNorm
                countAc++
            }
        }

        // Helper for fractional-lag linear interpolation to eliminate discrete hop quantization bias
        fun acAt(lag: Double): Double {
            val i0 = lag.toInt()
            if (i0 < minLag || i0 >= maxLag) return 0.0
            val frac = lag - i0
            return ac[i0] * (1.0 - frac) + ac[i0 + 1] * frac
        }

        // Evaluate continuous BPM grid (0.5 BPM step) using fundamental + 2x octave comb score
        var bestBpm = 120.0
        var bestWeighted = -1.0
        var bestLagDouble = 60.0 * framesPerSec / 120.0
        var candBpm = minBpm
        while (candBpm <= maxBpm) {
            val lagD = 60.0 * framesPerSec / candBpm
            val fundamental = acAt(lagD)
            val subOctave = if (lagD * 2.0 <= maxLag) acAt(lagD * 2.0) else fundamental * 0.5
            // Comb score breaks the half-time tie: 120 BPM reinforces itself at 2*lag (60 BPM),
            // whereas 60 BPM only sees 120s-level energy without a stronger 30 BPM pulse.
            val comb = 0.65 * fundamental + 0.35 * subOctave
            val weighted = comb * DspMath.tempoPriorWeight(candBpm.toFloat())
            if (weighted > bestWeighted) {
                bestWeighted = weighted
                bestBpm = candBpm
                bestLagDouble = lagD
            }
            candBpm += 0.5
        }

        val bpm = bestBpm.toFloat().coerceIn(60f, 190f)
        val rawPeak = acAt(bestLagDouble).coerceAtLeast(0.0)
        val avgPos = if (countAc > 0) sumAc / countAc else 0.0
        val peakRatio = if (avgPos > 1e-5) (rawPeak / avgPos).toFloat() else 0f
        val confidence = ((rawPeak * 1.4).coerceIn(0.0, 1.0) * 0.5 + ((peakRatio - 1f) / 3f).coerceIn(0f, 1f) * 0.5)
            .toFloat().coerceIn(0f, 1f)
        val rhythmStrength = (rawPeak * 2.2).toFloat().coerceIn(0f, 1f)

        return TempoEstimate(bpm = bpm, confidence = confidence, rhythmStrength = rhythmStrength)
    }

    private fun computeNormalizedCoeffVar(values: DoubleArray): Float {
        if (values.isEmpty()) return 0f
        val mean = values.average()
        if (mean <= 1e-9) return 0f
        var sq = 0.0
        for (v in values) {
            val d = v - mean
            sq += d * d
        }
        val std = sqrt(sq / values.size)
        return (std / mean).toFloat().coerceIn(0f, 5f)
    }

    companion object {
        const val EXTRACTOR_VERSION = "vibra-dsp-1.0.0"
    }
}
