package com.vibra.shared.ai.recommendation

import com.vibra.shared.ai.models.FeedbackType
import com.vibra.shared.ai.models.RecommendationItem
import com.vibra.shared.ai.models.RecommendationWeights
import com.vibra.shared.ai.models.SimilarityResult
import com.vibra.shared.ai.models.UserPreferenceProfile
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.Flow

interface SimilarityEngine {
    suspend fun computeSimilarity(
        seed: Song,
        candidate: Song,
        weights: RecommendationWeights = RecommendationWeights()
    ): SimilarityResult

    suspend fun findSimilarSongs(
        seed: Song,
        candidates: List<Song>,
        limit: Int = 20,
        weights: RecommendationWeights = RecommendationWeights()
    ): List<SimilarityResult>
}

interface RecommendationEngine {
    suspend fun getSimilarSongs(seed: Song, limit: Int = 20): List<RecommendationItem>
    suspend fun getSimilarArtists(seedArtist: String, limit: Int = 10): List<Pair<String, Float>>
    suspend fun getSimilarAlbums(seedAlbum: String, limit: Int = 10): List<Pair<String, Float>>
    suspend fun getRecommendedTracks(limit: Int = 25): List<RecommendationItem>
    suspend fun getRecommendedPlaylists(limit: Int = 6): List<Pair<String, List<Song>>>
}

interface UserPreferenceEngine {
    fun observeProfile(): Flow<UserPreferenceProfile>
    suspend fun recomputeProfile(): UserPreferenceProfile
    suspend fun recordFeedback(
        songId: String,
        feedbackType: FeedbackType,
        signalStrength: Float = 1.0f,
        context: String? = null
    )
    suspend fun removeFeedback(feedbackId: String)
    suspend fun resetProfile()
    suspend fun setPersonalizationEnabled(enabled: Boolean)
    suspend fun isPersonalizationEnabled(): Boolean
}
