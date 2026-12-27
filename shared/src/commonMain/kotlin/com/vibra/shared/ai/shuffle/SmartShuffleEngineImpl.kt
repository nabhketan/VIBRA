package com.vibra.shared.ai.shuffle

import com.vibra.shared.ai.models.ShuffleMode
import com.vibra.shared.ai.recommendation.ContentSimilarityEngine
import com.vibra.shared.ai.repository.AiAudioRepository
import com.vibra.shared.domain.model.Song
import kotlin.math.abs
import kotlin.random.Random

class SmartShuffleEngineImpl(
    private val aiAudioRepository: AiAudioRepository,
    private val similarityEngine: ContentSimilarityEngine
) : SmartShuffleEngine {

    override suspend fun shuffleQueue(
        songs: List<Song>,
        mode: ShuffleMode,
        anchorSong: Song?,
        seed: Long?
    ): List<Song> {
        val eligible = songs.filter { it.isAvailable }.distinctBy { it.id }
        if (eligible.size <= 1) return eligible
        val rng = if (seed != null) Random(seed) else Random.Default

        return when (mode) {
            ShuffleMode.NORMAL -> eligible.shuffled(rng)
            ShuffleMode.SMART -> smartShuffle(eligible, anchorSong, rng)
            ShuffleMode.SIMILAR_SONGS -> similarSongsShuffle(eligible, anchorSong, rng)
            ShuffleMode.ARTIST_MIX -> artistMixShuffle(eligible, anchorSong, rng)
        }
    }

    private suspend fun smartShuffle(
        songs: List<Song>,
        anchorSong: Song?,
        rng: Random
    ): List<Song> {
        val features = aiAudioRepository.getAllAudioFeatures()
        val classes = aiAudioRepository.getAllClassifications()
        val remaining = songs.toMutableList()
        val result = mutableListOf<Song>()

        val start = anchorSong?.let { a -> remaining.firstOrNull { it.id == a.id } }
            ?: remaining[rng.nextInt(remaining.size)]
        remaining.remove(start)
        result += start

        while (remaining.isNotEmpty()) {
            val prev = result.last()
            val prevArtist = (prev.normalizedArtist ?: prev.artistName.lowercase()).trim()
            val prevGenre = classes[prev.id]?.primaryGenre
            val prevEnergy = features[prev.id]?.energy ?: 0.5f

            val scored = remaining.map { cand ->
                val candArtist = (cand.normalizedArtist ?: cand.artistName.lowercase()).trim()
                val isKnownSameArtist = candArtist.isNotBlank() && candArtist != "unknown artist" && candArtist == prevArtist
                val sameArtistPenalty = if (isKnownSameArtist) -2.0f else 0f
                val genreVarietyBonus = if (prevGenre != null && classes[cand.id]?.primaryGenre != prevGenre) 0.25f else 0f
                val energySmoothBonus = (1f - abs((features[cand.id]?.energy ?: 0.5f) - prevEnergy)).coerceIn(0f, 1f) * 0.35f
                val recencyBonus = if ((cand.lastPlayedAt ?: 0L) == 0L) 0.20f else 0f
                val randomness = rng.nextFloat() * 0.65f
                cand to (sameArtistPenalty + genreVarietyBonus + energySmoothBonus + recencyBonus + randomness)
            }.sortedByDescending { it.second }

            val topK = scored.take(minOf(4, scored.size))
            val nonSameArtist = topK.filter { it.second > -1.0f }
            val pool = nonSameArtist.ifEmpty { topK }
            val pick = pool[rng.nextInt(pool.size)].first
            remaining.remove(pick)
            result += pick
        }
        return result
    }

    private suspend fun similarSongsShuffle(
        songs: List<Song>,
        anchorSong: Song?,
        rng: Random
    ): List<Song> {
        val anchor = anchorSong ?: songs[rng.nextInt(songs.size)]
        val features = aiAudioRepository.getAllAudioFeatures()
        val classes = aiAudioRepository.getAllClassifications()
        val anchorFeat = features[anchor.id]
        val anchorClass = classes[anchor.id]

        val ordered = songs.filter { it.id != anchor.id }
            .map { cand ->
                val sim = similarityEngine.computeFromCache(
                    anchor, cand, anchorFeat, features[cand.id], anchorClass, classes[cand.id],
                    com.vibra.shared.ai.models.RecommendationWeights()
                ).score
                cand to (sim + rng.nextFloat() * 0.12f)
            }
            .sortedByDescending { it.second }
            .map { it.first }
        return listOf(anchor) + ordered
    }

    private fun artistMixShuffle(
        songs: List<Song>,
        anchorSong: Song?,
        rng: Random
    ): List<Song> {
        val grouped = songs
            .groupBy { (it.normalizedArtist ?: it.artistName.lowercase()).trim() }
            .mapValues { (_, list) -> list.shuffled(rng).toMutableList() }
            .toMutableMap()

        val result = mutableListOf<Song>()
        var lastArtist: String? = null

        if (anchorSong != null) {
            val key = (anchorSong.normalizedArtist ?: anchorSong.artistName.lowercase()).trim()
            val bucket = grouped[key]
            if (bucket != null && bucket.remove(anchorSong)) {
                result += anchorSong
                lastArtist = key
                if (bucket.isEmpty()) grouped.remove(key)
            }
        }

        while (grouped.isNotEmpty()) {
            val candidates = grouped.keys.filter { it != lastArtist }.ifEmpty { grouped.keys.toList() }
            // Bias slightly toward artists with more remaining tracks so we finish evenly
            val weightedKey = candidates.maxByOrNull { grouped[it]!!.size + rng.nextFloat() * 1.5f }!!
            val bucket = grouped[weightedKey]!!
            result += bucket.removeAt(0)
            lastArtist = weightedKey
            if (bucket.isEmpty()) grouped.remove(weightedKey)
        }
        return result
    }
}
