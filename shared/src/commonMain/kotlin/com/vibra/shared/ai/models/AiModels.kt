package com.vibra.shared.ai.models

import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.serialization.Serializable

@Serializable
enum class AnalysisStage {
    METADATA,
    AUDIO_FEATURES,
    CLASSIFICATION
}

@Serializable
enum class AnalysisStatus {
    PENDING,
    ANALYZING,
    COMPLETED,
    FAILED,
    UNAVAILABLE,
    SKIPPED
}

@Serializable
enum class DuplicateMatchType {
    EXACT_FINGERPRINT,
    NORMALIZED_PATH,
    METADATA_MATCH
}

@Serializable
enum class ClassifierSource {
    METADATA,
    AUDIO_DSP,
    HYBRID,
    ML_MODEL,
    USER_OVERRIDE
}

@Serializable
enum class MoodCategory(val displayName: String) {
    HAPPY("Happy"),
    SAD("Sad"),
    ROMANTIC("Romantic"),
    CALM("Calm"),
    ENERGETIC("Energetic"),
    MOTIVATIONAL("Motivational"),
    MELANCHOLIC("Melancholic"),
    FOCUS("Focus"),
    PARTY("Party"),
    RELAXING("Relaxing")
}

@Serializable
enum class GenreCategory(val displayName: String) {
    POP("Pop"),
    ROCK("Rock"),
    HIP_HOP("Hip-hop"),
    ELECTRONIC("Electronic"),
    CLASSICAL("Classical"),
    JAZZ("Jazz"),
    PUNJABI("Punjabi"),
    BOLLYWOOD("Bollywood"),
    INDIE("Indie"),
    INSTRUMENTAL("Instrumental"),
    OTHER("Other")
}

@Serializable
enum class FeedbackType {
    FAVORITE,
    UNFAVORITE,
    PLAYLIST_ADD,
    REPEATED_PLAY,
    FULL_LISTEN,
    EARLY_SKIP,
    RECOMMENDATION_ACCEPT,
    RECOMMENDATION_REJECT,
    DISLIKE
}

@Serializable
enum class ShuffleMode {
    NORMAL,
    SMART,
    SIMILAR_SONGS,
    ARTIST_MIX
}

@Serializable
enum class AutoDJDecision {
    ACCEPTED,
    SKIPPED,
    REJECTED
}

@Serializable
data class TrackIdentity(
    val songId: String,
    val filePath: String,
    val normalizedPath: String,
    val fileFingerprint: String? = null,
    val fileSizeBytes: Long? = null,
    val lastModifiedMs: Long? = null,
    val sourceType: SourceType = SourceType.LOCAL
)

@Serializable
data class RawTrackMetadata(
    val filePath: String,
    val normalizedPath: String,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    val trackNumber: Int? = null,
    val durationMs: Long? = null,
    val audioFormat: String? = null,
    val mimeType: String? = null,
    val fileSizeBytes: Long? = null,
    val bitrateKbps: Int? = null,
    val lastModifiedMs: Long? = null,
    val fileFingerprint: String? = null,
    val artworkUri: String? = null,
    val isAvailable: Boolean = true,
    val errorMessage: String? = null
)

@Serializable
data class NormalizedTrackMetadata(
    val songId: String,
    val title: String,
    val normalizedTitle: String,
    val artistName: String,
    val normalizedArtist: String,
    val albumTitle: String,
    val normalizedAlbum: String,
    val genre: String? = null,
    val normalizedGenre: String? = null,
    val year: Int? = null,
    val trackNumber: Int? = null,
    val durationMs: Long,
    val audioFormat: String,
    val mimeType: String? = null,
    val fileSizeBytes: Long? = null,
    val bitrateKbps: Int? = null,
    val filePath: String,
    val normalizedPath: String,
    val fileFingerprint: String? = null,
    val lastModifiedMs: Long? = null,
    val artworkUri: String? = null,
    val sourceType: SourceType = SourceType.LOCAL,
    val isAvailable: Boolean = true,
    val metadataQualityScore: Float = 0f,
    val missingFields: List<String> = emptyList()
)

@Serializable
data class DuplicateGroup(
    val matchType: DuplicateMatchType,
    val matchKey: String,
    val songs: List<Song>,
    val primarySongId: String
)

@Serializable
data class TrackAnalysisState(
    val songId: String,
    val stage: AnalysisStage,
    val status: AnalysisStatus,
    val fileFingerprint: String? = null,
    val lastModifiedMs: Long? = null,
    val analysisVersion: String,
    val retryCount: Int = 0,
    val errorMessage: String? = null,
    val updatedAt: Long
)

@Serializable
data class AnalysisProgress(
    val stage: AnalysisStage = AnalysisStage.METADATA,
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isCancelled: Boolean = false,
    val totalCount: Int = 0,
    val processedCount: Int = 0,
    val completedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val unavailableCount: Int = 0,
    val currentTrackTitle: String? = null,
    val lastError: String? = null
)

@Serializable
data class StageStatusSummary(
    val stage: AnalysisStage,
    val pendingCount: Int = 0,
    val analyzingCount: Int = 0,
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val unavailableCount: Int = 0,
    val skippedCount: Int = 0
)

@Serializable
data class ModelVersionInfo(
    val id: String,
    val component: String,
    val version: String,
    val source: String,
    val license: String,
    val inputFormat: String,
    val supportedPlatforms: String,
    val isEnabled: Boolean = true,
    val registeredAt: Long
)

// Shared contracts for Stages 2–9 (no fake implementations in Stage 1)

@Serializable
data class AudioFeatures(
    val songId: String,
    val bpm: Float? = null,
    val tempoConfidence: Float? = null,
    val energy: Float? = null,
    val loudnessDb: Float? = null,
    val spectralCentroidHz: Float? = null,
    val spectralRolloffHz: Float? = null,
    val zeroCrossingRate: Float? = null,
    val spectralBandwidthHz: Float? = null,
    val rhythmStrength: Float? = null,
    val chroma: List<Float> = emptyList(),
    val instrumentalness: Float? = null,
    val danceability: Float? = null,
    val acousticness: Float? = null,
    val analyzedDurationMs: Long? = null,
    val sampleRateHz: Int? = null,
    val analysisVersion: String,
    val status: AnalysisStatus = AnalysisStatus.PENDING,
    val errorMessage: String? = null,
    val updatedAt: Long = 0L
)

@Serializable
data class LabelConfidence(
    val label: String,
    val confidence: Float,
    val source: ClassifierSource,
    val isUserOverride: Boolean = false
)

@Serializable
data class TrackClassificationResult(
    val songId: String,
    val moods: List<LabelConfidence> = emptyList(),
    val genres: List<LabelConfidence> = emptyList(),
    val primaryMood: String? = null,
    val primaryGenre: String? = null,
    val overallConfidence: Float = 0f,
    val source: ClassifierSource = ClassifierSource.METADATA,
    val isUserOverride: Boolean = false,
    val modelVersion: String,
    val updatedAt: Long = 0L
)

@Serializable
data class SimilarityResult(
    val songId: String,
    val score: Float,
    val factorBreakdown: Map<String, Float> = emptyMap()
)

@Serializable
data class RecommendationWeights(
    val genreWeight: Float = 0.25f,
    val bpmWeight: Float = 0.15f,
    val energyWeight: Float = 0.15f,
    val moodWeight: Float = 0.20f,
    val acousticWeight: Float = 0.10f,
    val artistWeight: Float = 0.05f,
    val preferenceWeight: Float = 0.10f
)

@Serializable
data class RecommendationItem(
    val song: Song,
    val score: Float,
    val reason: String,
    val factorBreakdown: Map<String, Float> = emptyMap()
)

@Serializable
data class SmartPlaylistCriteria(
    val title: String,
    val presetType: String? = null,
    val desiredMoods: List<String> = emptyList(),
    val desiredGenres: List<String> = emptyList(),
    val desiredLanguages: List<String> = emptyList(),
    val preferredArtists: List<String> = emptyList(),
    val excludedSongIds: Set<String> = emptySet(),
    val minEnergy: Float? = null,
    val maxEnergy: Float? = null,
    val minBpm: Float? = null,
    val maxBpm: Float? = null,
    val targetDurationMs: Long? = null,
    val sortEnergyAscending: Boolean? = null,
    val activity: String? = null,
    val rawPrompt: String = ""
)

@Serializable
data class GeneratedPlaylistResult(
    val name: String,
    val tracks: List<Song>,
    val totalDurationMs: Long,
    val criteria: SmartPlaylistCriteria,
    val note: String? = null
)

@Serializable
data class AutoDJState(
    val isEnabled: Boolean = false,
    val upcomingRecommendations: List<RecommendationItem> = emptyList(),
    val isGenerating: Boolean = false,
    val lastError: String? = null
)

@Serializable
data class UserPreferenceProfile(
    val artistWeights: Map<String, Float> = emptyMap(),
    val genreWeights: Map<String, Float> = emptyMap(),
    val moodWeights: Map<String, Float> = emptyMap(),
    val preferredBpmCenter: Float? = null,
    val preferredEnergyCenter: Float? = null,
    val isEnabled: Boolean = true,
    val lastUpdatedAt: Long = 0L
)
