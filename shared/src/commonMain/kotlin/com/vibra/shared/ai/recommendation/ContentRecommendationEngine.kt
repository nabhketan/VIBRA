package com.vibra.shared.ai.recommendation

import com.vibra.shared.ai.learning.SelfLearningEngine
import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.RecommendationItem
import com.vibra.shared.ai.models.RecommendationWeights
import com.vibra.shared.ai.models.TrackClassificationResult
import com.vibra.shared.ai.repository.AiAudioRepository
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.first
import kotlinx.datetime.Clock
import kotlin.math.roundToInt

class ContentRecommendationEngine(
    private val musicRepository: MusicRepository,
    private val aiAudioRepository: AiAudioRepository,
    private val similarityEngine: ContentSimilarityEngine,
    private val defaultWeights: RecommendationWeights = RecommendationWeights(),
    private val selfLearningEngine: SelfLearningEngine? = null
) : RecommendationEngine {

    override suspend fun getSimilarSongs(seed: Song, limit: Int): List<RecommendationItem> {
        val allSongs = musicRepository.observeAllSongs().first().filter { it.isAvailable && it.id != seed.id }
        val features = aiAudioRepository.getAllAudioFeatures()
        val classes = aiAudioRepository.getAllClassifications()
        val seedFeat = features[seed.id]
        val seedClass = classes[seed.id]

        val ranked = allSongs.mapNotNull { cand ->
            val sim = similarityEngine.computeFromCache(
                seed = seed,
                candidate = cand,
                seedFeat = seedFeat,
                candFeat = features[cand.id],
                seedClass = seedClass,
                candClass = classes[cand.id],
                weights = defaultWeights
            )
            val adj = selfLearningEngine?.scorePersonalization(
                song = cand,
                context = seedClass?.primaryMood,
                audioFeatures = features[cand.id],
                autoClassification = classes[cand.id]
            )
            if (adj?.isHardRejected == true) return@mapNotNull null
            val adjustedScore = (sim.score + (adj?.deltaScore ?: 0f) * defaultWeights.preferenceWeight.coerceAtLeast(0.25f)).coerceIn(0f, 1f)
            val baseReason = buildExplanation(seed, cand, seedFeat, features[cand.id], seedClass, classes[cand.id], sim.factorBreakdown)
            val reason = if (!adj?.reason.isNullOrBlank() && (adj?.deltaScore ?: 0f) >= 0.08f) {
                "${adj!!.reason} • $baseReason"
            } else {
                baseReason
            }
            RecommendationItem(
                song = cand,
                score = adjustedScore,
                reason = reason,
                factorBreakdown = sim.factorBreakdown
            )
        }.sortedByDescending { it.score }
            .take(limit)

        ranked.forEach { item ->
            aiAudioRepository.recordRecommendation(item.song.id, seed.id, item.score, item.reason)
        }
        return ranked
    }

    override suspend fun getSimilarArtists(seedArtist: String, limit: Int): List<Pair<String, Float>> {
        val allSongs = musicRepository.observeAllSongs().first().filter { it.isAvailable }
        val seedSongs = allSongs.filter { it.artistName.equals(seedArtist, ignoreCase = true) }
        if (seedSongs.isEmpty()) return emptyList()
        val features = aiAudioRepository.getAllAudioFeatures()
        val classes = aiAudioRepository.getAllClassifications()

        val byArtist = allSongs
            .filter { !it.artistName.equals(seedArtist, ignoreCase = true) && !it.artistName.equals("Unknown Artist", true) }
            .groupBy { it.artistName }

        return byArtist.map { (artist, tracks) ->
            val scores = tracks.flatMap { cand ->
                seedSongs.take(3).map { s ->
                    similarityEngine.computeFromCache(s, cand, features[s.id], features[cand.id], classes[s.id], classes[cand.id], defaultWeights).score
                }
            }
            artist to (scores.average().toFloat())
        }.sortedByDescending { it.second }
            .take(limit)
    }

    override suspend fun getSimilarAlbums(seedAlbum: String, limit: Int): List<Pair<String, Float>> {
        val allSongs = musicRepository.observeAllSongs().first().filter { it.isAvailable }
        val seedSongs = allSongs.filter { it.albumTitle.equals(seedAlbum, ignoreCase = true) }
        if (seedSongs.isEmpty()) return emptyList()
        val features = aiAudioRepository.getAllAudioFeatures()
        val classes = aiAudioRepository.getAllClassifications()

        val byAlbum = allSongs
            .filter { !it.albumTitle.equals(seedAlbum, ignoreCase = true) && !it.albumTitle.equals("Unknown Album", true) }
            .groupBy { it.albumTitle }

        return byAlbum.map { (album, tracks) ->
            val scores = tracks.flatMap { cand ->
                seedSongs.take(3).map { s ->
                    similarityEngine.computeFromCache(s, cand, features[s.id], features[cand.id], classes[s.id], classes[cand.id], defaultWeights).score
                }
            }
            album to (scores.average().toFloat())
        }.sortedByDescending { it.second }
            .take(limit)
    }

    override suspend fun getRecommendedTracks(limit: Int): List<RecommendationItem> {
        val allSongs = musicRepository.observeAllSongs().first().filter { it.isAvailable }
        if (allSongs.isEmpty()) return emptyList()
        val features = aiAudioRepository.getAllAudioFeatures()
        val classes = aiAudioRepository.getAllClassifications()
        val recentRecCutoff = Clock.System.now().toEpochMilliseconds() - 600_000L
        val recentlyRecIds = aiAudioRepository.getRecentlyRecommendedSongIds(recentRecCutoff)

        // Seed from favorites / most played / highest quality analyzed tracks
        val seeds = allSongs
            .filter { it.isFavorite || it.playCount > 0 }
            .sortedByDescending { (if (it.isFavorite) 10L else 0L) + it.playCount }
            .take(5)
            .ifEmpty {
                allSongs.filter { features[it.id]?.energy != null }
                    .sortedByDescending { it.metadataQuality }
                    .take(3)
            }
        if (seeds.isEmpty()) return emptyList()

        val seedIds = seeds.map { it.id }.toSet()
        return allSongs
            .filter { it.id !in seedIds }
            .mapNotNull { cand ->
                val best = seeds.map { s ->
                    s to similarityEngine.computeFromCache(s, cand, features[s.id], features[cand.id], classes[s.id], classes[cand.id], defaultWeights)
                }.maxByOrNull { it.second.score }!!
                val adj = selfLearningEngine?.scorePersonalization(
                    song = cand,
                    context = null,
                    audioFeatures = features[cand.id],
                    autoClassification = classes[cand.id]
                )
                if (adj?.isHardRejected == true) return@mapNotNull null
                val repeatPenalty = if (cand.id in recentlyRecIds) 0.85f else 1.0f
                val adjustedScore = ((best.second.score + (adj?.deltaScore ?: 0f) * 0.45f) * repeatPenalty).coerceIn(0f, 1f)
                val baseReason = buildExplanation(best.first, cand, features[best.first.id], features[cand.id], classes[best.first.id], classes[cand.id], best.second.factorBreakdown)
                val reason = if (!adj?.reason.isNullOrBlank() && (adj?.deltaScore ?: 0f) >= 0.08f) {
                    "${adj!!.reason} • $baseReason"
                } else {
                    baseReason
                }
                RecommendationItem(
                    song = cand,
                    score = adjustedScore,
                    reason = reason,
                    factorBreakdown = best.second.factorBreakdown
                )
            }
            .sortedByDescending { it.score }
            .take(limit)
    }

    override suspend fun getRecommendedPlaylists(limit: Int): List<Pair<String, List<Song>>> {
        val allSongs = musicRepository.observeAllSongs().first().filter { it.isAvailable }
        val classes = aiAudioRepository.getAllClassifications()
        return allSongs
            .mapNotNull { s -> classes[s.id]?.primaryMood?.let { mood -> mood to s } }
            .groupBy({ it.first }, { it.second })
            .entries
            .filter { it.value.size >= 2 }
            .sortedByDescending { it.value.size }
            .take(limit)
            .map { (mood, list) -> "$mood Mix" to list }
    }

    private fun buildExplanation(
        seed: Song,
        cand: Song,
        seedFeat: AudioFeatures?,
        candFeat: AudioFeatures?,
        seedClass: TrackClassificationResult?,
        candClass: TrackClassificationResult?,
        breakdown: Map<String, Float>
    ): String {
        val reasons = mutableListOf<String>()
        if ((breakdown["bpm"] ?: 0f) >= 0.72f && seedFeat?.bpm != null && candFeat?.bpm != null) {
            reasons += "similar BPM (${candFeat.bpm.roundToInt()} vs ${seedFeat.bpm.roundToInt()})"
        }
        if ((breakdown["energy"] ?: 0f) >= 0.72f && seedFeat?.energy != null && candFeat?.energy != null) {
            reasons += "matching energy (${fmt2(candFeat.energy)} vs ${fmt2(seedFeat.energy)})"
        }
        val sharedMood = seedClass?.moods?.map { it.label }?.intersect(candClass?.moods?.map { it.label }.orEmpty().toSet())?.firstOrNull()
        if (sharedMood != null) {
            reasons += "shared $sharedMood mood"
        }
        val sharedGenre = seedClass?.genres?.map { it.label }?.intersect(candClass?.genres?.map { it.label }.orEmpty().toSet())?.firstOrNull()
        if (sharedGenre != null) {
            reasons += "$sharedGenre style"
        }
        if ((breakdown["artist"] ?: 0f) >= 0.99f) {
            reasons += "same artist (${cand.artistName})"
        }
        return if (reasons.isEmpty()) {
            "Closest acoustic match to \"${seed.title}\""
        } else {
            reasons.take(3).joinToString(", ").replaceFirstChar { it.uppercase() }
        }
    }

    private fun fmt2(v: Float): String = "%.2f".format(v)
}
