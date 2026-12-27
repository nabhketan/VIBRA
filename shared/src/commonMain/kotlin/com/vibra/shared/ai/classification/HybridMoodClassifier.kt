package com.vibra.shared.ai.classification

import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.ClassifierSource
import com.vibra.shared.ai.models.LabelConfidence
import com.vibra.shared.ai.models.MoodCategory
import com.vibra.shared.domain.model.Song
import kotlin.math.abs

/**
 * Estimates musical mood characteristics primarily from extracted DSP audio features.
 * Note: Describes acoustic/musical characteristics only — does NOT claim to know the listener's emotional state.
 */
class HybridMoodClassifier : MoodClassifier {

    override val modelVersion: String = MODEL_VERSION

    override suspend fun classifyMoods(song: Song, audioFeatures: AudioFeatures?): List<LabelConfidence> {
        if (audioFeatures == null || audioFeatures.bpm == null || audioFeatures.energy == null) {
            return emptyList()
        }

        val bpm = audioFeatures.bpm
        val energy = audioFeatures.energy
        val loudness = audioFeatures.loudnessDb ?: -16f
        val centroid = audioFeatures.spectralCentroidHz ?: 1800f
        val rhythm = audioFeatures.rhythmStrength ?: 0.3f
        val dance = audioFeatures.danceability ?: 0.4f
        val acoustic = audioFeatures.acousticness ?: 0.3f
        val instr = audioFeatures.instrumentalness ?: 0.3f
        val brightness = ((centroid - 700f) / 3000f).coerceIn(0f, 1f)
        val loudNorm = ((loudness + 30f) / 24f).coerceIn(0f, 1f)
        val modeBalance = estimateMajorTendency(audioFeatures.chroma) // 0=minor-leaning, 1=major-leaning

        val rawScores = linkedMapOf<MoodCategory, Float>()

        // Energetic: high energy, louder, stronger rhythm, faster tempo
        rawScores[MoodCategory.ENERGETIC] = (
            0.38f * energy +
                0.24f * rhythm +
                0.18f * loudNorm +
                0.20f * rangeFit(bpm, 118f, 170f, 28f)
            ).coerceIn(0f, 1f)

        // Party: high danceability + strong rhythm + bright + upbeat energy
        rawScores[MoodCategory.PARTY] = (
            0.35f * dance +
                0.25f * energy +
                0.20f * rhythm +
                0.20f * rangeFit(bpm, 108f, 140f, 22f)
            ).coerceIn(0f, 1f)

        // Motivational: driving energy + upbeat tempo + positive brightness/major balance
        rawScores[MoodCategory.MOTIVATIONAL] = (
            0.34f * energy +
                0.26f * rangeFit(bpm, 112f, 156f, 26f) +
                0.20f * modeBalance +
                0.20f * loudNorm
            ).coerceIn(0f, 1f)

        // Happy: brighter spectrum + moderate-to-high tempo + major-leaning harmony + danceable
        rawScores[MoodCategory.HAPPY] = (
            0.32f * modeBalance +
                0.28f * brightness +
                0.22f * dance +
                0.18f * rangeFit(bpm, 102f, 138f, 26f)
            ).coerceIn(0f, 1f)

        // Calm: low energy + softer loudness + acoustic warmth + slower tempo
        rawScores[MoodCategory.CALM] = (
            0.36f * (1f - energy) +
                0.26f * acoustic +
                0.20f * (1f - rhythm) +
                0.18f * rangeFit(bpm, 60f, 102f, 24f)
            ).coerceIn(0f, 1f)

        // Relaxing: softer loudness + warm spectrum + low brightness + calm rhythm
        rawScores[MoodCategory.RELAXING] = (
            0.34f * (1f - energy) +
                0.26f * (1f - brightness) +
                0.24f * acoustic +
                0.16f * (1f - dance)
            ).coerceIn(0f, 1f)

        // Focus: steady instrumental texture + moderate/low energy + steady gentle tempo
        rawScores[MoodCategory.FOCUS] = (
            0.38f * instr +
                0.24f * (1f - energy * 0.7f).coerceIn(0f, 1f) +
                0.20f * (1f - abs(rhythm - 0.35f) * 2f).coerceIn(0f, 1f) +
                0.18f * acoustic
            ).coerceIn(0f, 1f)

        // Romantic: moderate-low tempo + warm/acoustic tone + moderate energy
        rawScores[MoodCategory.ROMANTIC] = (
            0.30f * acoustic +
                0.26f * rangeFit(bpm, 70f, 108f, 20f) +
                0.24f * (1f - abs(energy - 0.42f) * 2.2f).coerceIn(0f, 1f) +
                0.20f * (1f - brightness * 0.7f).coerceIn(0f, 1f)
            ).coerceIn(0f, 1f)

        // Sad: slower tempo + low brightness + minor-leaning harmony + lower energy
        rawScores[MoodCategory.SAD] = (
            0.30f * (1f - energy) +
                0.28f * (1f - modeBalance) +
                0.22f * (1f - brightness) +
                0.20f * rangeFit(bpm, 60f, 96f, 22f)
            ).coerceIn(0f, 1f)

        // Melancholic: darker tone + minor-leaning + lower rhythm + acoustic/subdued
        rawScores[MoodCategory.MELANCHOLIC] = (
            0.28f * (1f - brightness) +
                0.28f * (1f - modeBalance) +
                0.24f * acoustic +
                0.20f * (1f - loudNorm)
            ).coerceIn(0f, 1f)

        // Return top up to 3 moods meeting a minimum meaningful confidence threshold
        return rawScores.entries
            .sortedByDescending { it.value }
            .filterIndexed { idx, entry -> idx == 0 || entry.value >= 0.48f }
            .take(3)
            .map { (mood, score) ->
                LabelConfidence(
                    label = mood.displayName,
                    confidence = score,
                    source = ClassifierSource.AUDIO_DSP,
                    isUserOverride = false
                )
            }
    }

    /**
     * Rough Krumhansl-inspired major vs minor chroma correlation across all 12 transpositions.
     * Returns value in [0f, 1f] (>0.5 leans major, <0.5 leans minor).
     */
    private fun estimateMajorTendency(chroma: List<Float>): Float {
        if (chroma.size != 12) return 0.5f
        val majorProfile = floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f)
        val minorProfile = floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f)
        var bestMajor = -1f
        var bestMinor = -1f
        for (shift in 0 until 12) {
            var mDot = 0f
            var minDot = 0f
            for (i in 0 until 12) {
                val c = chroma[(i + shift) % 12]
                mDot += c * majorProfile[i]
                minDot += c * minorProfile[i]
            }
            if (mDot > bestMajor) bestMajor = mDot
            if (minDot > bestMinor) bestMinor = minDot
        }
        val diff = (bestMajor - bestMinor) / (bestMajor + bestMinor + 1e-6f)
        return (0.5f + diff * 2.5f).coerceIn(0f, 1f)
    }

    private fun rangeFit(value: Float, low: Float, high: Float, falloff: Float): Float {
        return when {
            value in low..high -> 1f
            value < low -> (1f - (low - value) / falloff).coerceIn(0f, 1f)
            else -> (1f - (value - high) / falloff).coerceIn(0f, 1f)
        }
    }

    companion object {
        const val MODEL_VERSION = "vibra-mood-dsp-1.0.0"
    }
}
