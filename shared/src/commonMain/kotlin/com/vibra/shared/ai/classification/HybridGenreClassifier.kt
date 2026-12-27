package com.vibra.shared.ai.classification

import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.ClassifierSource
import com.vibra.shared.ai.models.GenreCategory
import com.vibra.shared.ai.models.LabelConfidence
import com.vibra.shared.domain.model.Song

/**
 * Hybrid genre classifier combining:
 * 1. Explicit embedded metadata genre tags (when present & valid — never raw filename keywords).
 * 2. Measured audio DSP feature profiles (BPM, energy, spectral centroid/rolloff, rhythm,
 *    acousticness, instrumentalness, danceability).
 */
class HybridGenreClassifier : GenreClassifier {

    override val modelVersion: String = MODEL_VERSION

    override suspend fun classifyGenres(song: Song, audioFeatures: AudioFeatures?): List<LabelConfidence> {
        val scores = linkedMapOf<GenreCategory, Float>()
        var hasMetadataHit = false

        // A. Embedded Genre tag signal (ignores junk/website strings)
        val metaGenre = song.genre?.trim()?.lowercase()?.takeIf { it.isNotBlank() && it != "unknown" }
        if (metaGenre != null) {
            mapMetadataGenre(metaGenre)?.let { (cat, conf) ->
                scores[cat] = (scores[cat] ?: 0f) + conf
                hasMetadataHit = true
            }
        }

        // B. Audio DSP profile scores (actual measured signal characteristics)
        if (audioFeatures != null && audioFeatures.bpm != null && audioFeatures.energy != null) {
            val bpm = audioFeatures.bpm
            val energy = audioFeatures.energy
            val centroid = audioFeatures.spectralCentroidHz ?: 1800f
            val rolloff = audioFeatures.spectralRolloffHz ?: 4500f
            val zcr = audioFeatures.zeroCrossingRate ?: 0.08f
            val rhythm = audioFeatures.rhythmStrength ?: 0.3f
            val dance = audioFeatures.danceability ?: 0.4f
            val acoustic = audioFeatures.acousticness ?: 0.3f
            val instr = audioFeatures.instrumentalness ?: 0.3f
            val brightness = ((centroid - 700f) / 3000f).coerceIn(0f, 1f)

            fun addDsp(cat: GenreCategory, s: Float) {
                val clamped = s.coerceIn(0f, 1f)
                val existing = scores[cat] ?: 0f
                scores[cat] = if (hasMetadataHit) (existing * 0.65f + clamped * 0.55f).coerceIn(0f, 1f)
                else maxOf(existing, clamped)
            }

            // Electronic: high brightness, strong rhythm/dance, high rolloff, steady energy, 118..150 BPM
            addDsp(
                GenreCategory.ELECTRONIC,
                0.28f * brightness + 0.25f * rhythm + 0.20f * dance + 0.15f * energy +
                    0.12f * fit(bpm, 116f, 152f, 26f)
            )
            // Pop: balanced high-mid brightness, catchy 98..134 BPM, danceable, non-acoustic leaning
            addDsp(
                GenreCategory.POP,
                0.28f * dance + 0.24f * energy + 0.24f * fit(bpm, 96f, 134f, 26f) +
                    0.14f * brightness + 0.10f * (1f - instr * 0.6f)
            )
            // Hip-hop: strong beat at 75..106 BPM (or 140..165 trap), solid bass/lower centroid, punchy rhythm
            val hiphopTempo = maxOf(fit(bpm, 75f, 108f, 18f), fit(bpm, 138f, 165f, 18f) * 0.85f)
            addDsp(
                GenreCategory.HIP_HOP,
                0.35f * hiphopTempo + 0.28f * rhythm + 0.22f * dance + 0.15f * (1f - acoustic * 0.5f)
            )
            // Rock: high energy + higher ZCR/rolloff + moderate-high tempo + lower acousticness
            addDsp(
                GenreCategory.ROCK,
                0.32f * energy + 0.24f * (zcr / 0.15f).coerceIn(0f, 1f) +
                    0.22f * (rolloff / 6000f).coerceIn(0f, 1f) + 0.22f * (1f - acoustic)
            )
            // Indie: moderate energy, warm/mid acousticness, moderate tempo 85..128 BPM
            addDsp(
                GenreCategory.INDIE,
                0.30f * acoustic + 0.28f * fit(energy, 0.30f, 0.68f, 0.25f) +
                    0.24f * fit(bpm, 85f, 128f, 24f) + 0.18f * (1f - absDiff(brightness, 0.45f) * 2f).coerceIn(0f, 1f)
            )
            // Instrumental: high instrumentalness + lower energy/brightness
            addDsp(
                GenreCategory.INSTRUMENTAL,
                0.55f * instr + 0.25f * acoustic + 0.20f * (1f - rhythm * 0.6f)
            )
            // Classical: very high acousticness + high instrumentalness + softer energy + gentler rhythm
            addDsp(
                GenreCategory.CLASSICAL,
                0.35f * acoustic + 0.30f * instr + 0.20f * (1f - energy) + 0.15f * (1f - rhythm)
            )
            // Jazz: warm acousticness + moderate instrumentalness + mid tempo + moderate rhythm
            addDsp(
                GenreCategory.JAZZ,
                0.32f * acoustic + 0.26f * instr + 0.22f * fit(bpm, 76f, 128f, 24f) +
                    0.20f * fit(energy, 0.20f, 0.58f, 0.25f)
            )
        }

        if (scores.isEmpty()) {
            return listOf(
                LabelConfidence(
                    label = GenreCategory.OTHER.displayName,
                    confidence = 0.2f,
                    source = ClassifierSource.METADATA
                )
            )
        }

        val source = when {
            hasMetadataHit && audioFeatures?.bpm != null -> ClassifierSource.HYBRID
            audioFeatures?.bpm != null -> ClassifierSource.AUDIO_DSP
            else -> ClassifierSource.METADATA
        }

        return scores.entries
            .sortedByDescending { it.value }
            .filterIndexed { idx, entry -> idx == 0 || entry.value >= 0.52f }
            .take(3)
            .map { (cat, score) ->
                LabelConfidence(
                    label = cat.displayName,
                    confidence = score.coerceIn(0f, 1f),
                    source = source,
                    isUserOverride = false
                )
            }
    }

    private fun mapMetadataGenre(g: String): Pair<GenreCategory, Float>? {
        return when {
            "punjabi" in g || "bhangra" in g -> GenreCategory.PUNJABI to 0.90f
            "bollywood" in g || "hindi" in g || "filmi" in g || "desi" in g || "indian pop" in g -> GenreCategory.BOLLYWOOD to 0.88f
            "hip hop" in g || "hip-hop" in g || "hiphop" in g || "rap" in g || "trap" in g -> GenreCategory.HIP_HOP to 0.88f
            "edm" in g || "electronic" in g || "synth" in g || "house" in g || "techno" in g || "trance" in g -> GenreCategory.ELECTRONIC to 0.88f
            "rock" in g || "metal" in g || "punk" in g || "grunge" in g || "alt rock" in g -> GenreCategory.ROCK to 0.86f
            "classic" in g || "orchestra" in g || "symphon" in g || "baroque" in g -> GenreCategory.CLASSICAL to 0.90f
            "jazz" in g || "blues" in g || "swing" in g || "bossa" in g -> GenreCategory.JAZZ to 0.88f
            "indie" in g || "alternative" in g || "folk" in g || "singer" in g -> GenreCategory.INDIE to 0.84f
            "instrument" in g || "ambient" in g || "lo-fi" in g || "lofi" in g || "soundtrack" in g -> GenreCategory.INSTRUMENTAL to 0.84f
            "pop" in g || "dance" in g || "k-pop" in g -> GenreCategory.POP to 0.82f
            else -> null
        }
    }

    private fun fit(value: Float, low: Float, high: Float, falloff: Float): Float {
        return when {
            value in low..high -> 1f
            value < low -> (1f - (low - value) / falloff).coerceIn(0f, 1f)
            else -> (1f - (value - high) / falloff).coerceIn(0f, 1f)
        }
    }

    private fun absDiff(a: Float, b: Float): Float = kotlin.math.abs(a - b)

    companion object {
        const val MODEL_VERSION = "vibra-genre-hybrid-1.0.0"
    }
}
