package com.vibra.shared.ai.recommendation

import com.vibra.shared.ai.analysis.DspMath
import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.RecommendationWeights
import com.vibra.shared.ai.models.SimilarityResult
import com.vibra.shared.ai.models.TrackClassificationResult
import com.vibra.shared.ai.repository.AiAudioRepository
import com.vibra.shared.domain.model.Song
import kotlin.math.abs

class ContentSimilarityEngine(
    private val aiAudioRepository: AiAudioRepository
) : SimilarityEngine {

    override suspend fun computeSimilarity(
        seed: Song,
        candidate: Song,
        weights: RecommendationWeights
    ): SimilarityResult {
        val features = aiAudioRepository.getAllAudioFeatures()
        val classes = aiAudioRepository.getAllClassifications()
        return computeFromCache(
            seed = seed,
            candidate = candidate,
            seedFeat = features[seed.id],
            candFeat = features[candidate.id],
            seedClass = classes[seed.id],
            candClass = classes[candidate.id],
            weights = weights
        )
    }

    override suspend fun findSimilarSongs(
        seed: Song,
        candidates: List<Song>,
        limit: Int,
        weights: RecommendationWeights
    ): List<SimilarityResult> {
        val features = aiAudioRepository.getAllAudioFeatures()
        val classes = aiAudioRepository.getAllClassifications()
        val seedFeat = features[seed.id]
        val seedClass = classes[seed.id]

        return candidates
            .asSequence()
            .filter { it.id != seed.id && it.isAvailable }
            .map { cand ->
                computeFromCache(
                    seed = seed,
                    candidate = cand,
                    seedFeat = seedFeat,
                    candFeat = features[cand.id],
                    seedClass = seedClass,
                    candClass = classes[cand.id],
                    weights = weights
                )
            }
            .sortedByDescending { it.score }
            .take(limit)
            .toList()
    }

    fun computeFromCache(
        seed: Song,
        candidate: Song,
        seedFeat: AudioFeatures?,
        candFeat: AudioFeatures?,
        seedClass: TrackClassificationResult?,
        candClass: TrackClassificationResult?,
        weights: RecommendationWeights
    ): SimilarityResult {
        val breakdown = linkedMapOf<String, Float>()
        var weightedSum = 0f
        var totalWeight = 0f

        // 1. Genre similarity (weighted cosine of genre label confidences)
        val genreSim = labelCosine(
            seedClass?.genres?.associate { it.label to it.confidence }.orEmpty(),
            candClass?.genres?.associate { it.label to it.confidence }.orEmpty()
        )
        if (genreSim != null) {
            breakdown["genre"] = genreSim
            weightedSum += genreSim * weights.genreWeight
            totalWeight += weights.genreWeight
        }

        // 2. Mood similarity (weighted cosine of mood label confidences)
        val moodSim = labelCosine(
            seedClass?.moods?.associate { it.label to it.confidence }.orEmpty(),
            candClass?.moods?.associate { it.label to it.confidence }.orEmpty()
        )
        if (moodSim != null) {
            breakdown["mood"] = moodSim
            weightedSum += moodSim * weights.moodWeight
            totalWeight += weights.moodWeight
        }

        // 3. BPM similarity (tolerates close tempo and octave half/double-time gently)
        if (seedFeat?.bpm != null && candFeat?.bpm != null) {
            val directDiff = abs(seedFeat.bpm - candFeat.bpm)
            val halfDiff = minOf(abs(seedFeat.bpm - candFeat.bpm * 2f), abs(seedFeat.bpm * 2f - candFeat.bpm))
            val directSim = (1f - directDiff / 50f).coerceIn(0f, 1f)
            val octaveSim = ((1f - halfDiff / 35f).coerceIn(0f, 1f)) * 0.7f
            val bpmSim = maxOf(directSim, octaveSim)
            breakdown["bpm"] = bpmSim
            weightedSum += bpmSim * weights.bpmWeight
            totalWeight += weights.bpmWeight
        }

        // 4. Energy & loudness similarity
        if (seedFeat?.energy != null && candFeat?.energy != null) {
            val eSim = (1f - abs(seedFeat.energy - candFeat.energy) / 0.7f).coerceIn(0f, 1f)
            breakdown["energy"] = eSim
            weightedSum += eSim * weights.energyWeight
            totalWeight += weights.energyWeight
        }

        // 5. Acoustic / spectral / harmonic (chroma) vector cosine similarity
        if (seedFeat != null && candFeat != null &&
            seedFeat.spectralCentroidHz != null && candFeat.spectralCentroidHz != null
        ) {
            val vecA = floatArrayOf(
                seedFeat.acousticness ?: 0.3f,
                seedFeat.instrumentalness ?: 0.3f,
                seedFeat.danceability ?: 0.4f,
                seedFeat.rhythmStrength ?: 0.3f,
                ((seedFeat.spectralCentroidHz - 500f) / 4000f).coerceIn(0f, 1f),
                ((seedFeat.spectralRolloffHz ?: 4000f) / 10000f).coerceIn(0f, 1f),
                ((seedFeat.zeroCrossingRate ?: 0.08f) / 0.25f).coerceIn(0f, 1f),
                (((seedFeat.loudnessDb ?: -16f) + 35f) / 30f).coerceIn(0f, 1f)
            )
            val vecB = floatArrayOf(
                candFeat.acousticness ?: 0.3f,
                candFeat.instrumentalness ?: 0.3f,
                candFeat.danceability ?: 0.4f,
                candFeat.rhythmStrength ?: 0.3f,
                ((candFeat.spectralCentroidHz - 500f) / 4000f).coerceIn(0f, 1f),
                ((candFeat.spectralRolloffHz ?: 4000f) / 10000f).coerceIn(0f, 1f),
                ((candFeat.zeroCrossingRate ?: 0.08f) / 0.25f).coerceIn(0f, 1f),
                (((candFeat.loudnessDb ?: -16f) + 35f) / 30f).coerceIn(0f, 1f)
            )
            val spectralCos = DspMath.cosineSimilarity(vecA, vecB)
            val chromaCos = if (seedFeat.chroma.size == 12 && candFeat.chroma.size == 12) {
                DspMath.cosineSimilarity(seedFeat.chroma.toFloatArray(), candFeat.chroma.toFloatArray())
            } else spectralCos
            val acousticSim = (0.70f * spectralCos + 0.30f * chromaCos).coerceIn(0f, 1f)
            breakdown["acoustic"] = acousticSim
            weightedSum += acousticSim * weights.acousticWeight
            totalWeight += weights.acousticWeight
        }

        // 6. Artist similarity (exact normalized artist or partial shared artist token)
        val normSeedArtist = (seed.normalizedArtist ?: seed.artistName.lowercase()).trim()
        val normCandArtist = (candidate.normalizedArtist ?: candidate.artistName.lowercase()).trim()
        val artistSim = when {
            normSeedArtist.isBlank() || normCandArtist.isBlank() ||
                normSeedArtist == "unknown artist" || normCandArtist == "unknown artist" -> 0f
            normSeedArtist == normCandArtist -> 1f
            normSeedArtist.contains(normCandArtist) || normCandArtist.contains(normSeedArtist) -> 0.5f
            else -> 0f
        }
        breakdown["artist"] = artistSim
        weightedSum += artistSim * weights.artistWeight
        totalWeight += weights.artistWeight

        val score = if (totalWeight > 0f) (weightedSum / totalWeight).coerceIn(0f, 1f) else 0f
        return SimilarityResult(
            songId = candidate.id,
            score = score,
            factorBreakdown = breakdown
        )
    }

    private fun labelCosine(a: Map<String, Float>, b: Map<String, Float>): Float? {
        if (a.isEmpty() || b.isEmpty()) return null
        val keys = (a.keys + b.keys).toList()
        val va = FloatArray(keys.size) { a[keys[it]] ?: 0f }
        val vb = FloatArray(keys.size) { b[keys[it]] ?: 0f }
        return DspMath.cosineSimilarity(va, vb)
    }
}
