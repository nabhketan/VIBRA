package com.vibra.shared.ai.learning

import kotlinx.serialization.Serializable

@Serializable
enum class PlaylistOrigin {
    USER_CREATED,
    AI_GENERATED
}

@Serializable
enum class CorrectionDomain {
    MOOD,
    GENRE,
    PLAYLIST_CONTEXT,
    CHARACTERISTICS
}

@Serializable
enum class PlaylistFeedbackAction {
    ADDED_TO_USER,
    MOVED_IN,
    REMOVED_FROM_AI,
    TEACH_PREFERENCE
}

@Serializable
enum class RecommendationFeedbackAction {
    LIKE,
    DISLIKE,
    UNSUITABLE,
    ACCEPT,
    SKIP
}

@Serializable
enum class ClassificationPriorityLevel(val rank: Int, val label: String) {
    EXPLICIT_TRACK_OVERRIDE(1, "Explicit User Correction"),
    EXPLICIT_USER_PREFERENCE(2, "Explicit User Preference"),
    LEARNED_CONTEXT_PATTERN(3, "Learned Preference Pattern"),
    AUDIO_DSP(4, "Audio Feature Analysis"),
    DEFAULT_RULE(5, "Default Rule")
}

@Serializable
data class UserCorrectionRecord(
    val id: String,
    val songId: String,
    val songTitle: String = "",
    val domain: CorrectionDomain,
    val originalValue: String? = null,
    val correctedValue: String,
    val playlistContext: String? = null,
    val feedbackType: String,
    val explicitness: Float = 1.0f,
    val weight: Float = 1.0f,
    val source: String = "USER_UI",
    val supersedesId: String? = null,
    val isUndone: Boolean = false,
    val createdAt: Long
)

@Serializable
data class TrackOverrideRecord(
    val songId: String,
    val contextType: String, // "MOOD", "GENRE", "PLAYLIST_FIT", "PLAYLIST_REJECT", "CHARACTERISTICS"
    val contextKey: String,  // "GLOBAL" or playlist/context name (e.g. "Gym Mode")
    val originalValue: String? = null,
    val correctedValue: String,
    val confidence: Float = 1.0f,
    val source: String = "USER_OVERRIDE",
    val correctionId: String? = null,
    val isActive: Boolean = true,
    val updatedAt: Long
)

@Serializable
data class PreferenceProfileRecord(
    val profileId: String = DEFAULT_PROFILE_ID,
    val isPersonalizationEnabled: Boolean = true,
    val totalCorrections: Int = 0,
    val totalFeedback: Int = 0,
    val preferredBpmCenter: Float? = null,
    val preferredEnergyCenter: Float? = null,
    val decayHalfLifeDays: Float = 60.0f,
    val updatedAt: Long = 0L
) {
    companion object {
        const val DEFAULT_PROFILE_ID = "default_local"
    }
}

@Serializable
data class PlaylistFeedbackRecord(
    val id: String,
    val playlistId: String? = null,
    val songId: String,
    val playlistOrigin: PlaylistOrigin,
    val action: PlaylistFeedbackAction,
    val originalContext: String? = null,
    val targetContext: String? = null,
    val weight: Float = 1.0f,
    val isUndone: Boolean = false,
    val createdAt: Long
)

@Serializable
data class LearnedPatternRecord(
    val patternId: String,
    val targetContext: String,
    val originalContext: String? = null,
    val genreLabel: String? = null,
    val moodLabel: String? = null,
    val artistKey: String? = null,
    val bpmCenter: Float? = null,
    val bpmSpread: Float = 24.0f,
    val energyCenter: Float? = null,
    val energySpread: Float = 0.22f,
    val acousticCenter: Float? = null,
    val supportCount: Int = 0,
    val positiveWeight: Float = 0.0f,
    val negativeWeight: Float = 0.0f,
    val confidence: Float = 0.0f,
    val lastReinforcedAt: Long = 0L,
    val isUserEdited: Boolean = false,
    val isEnabled: Boolean = true
)

@Serializable
data class RecommendationFeedbackRecord(
    val id: String,
    val songId: String,
    val seedSongId: String? = null,
    val context: String? = null,
    val action: RecommendationFeedbackAction,
    val weight: Float = 1.0f,
    val reasonSnapshot: String? = null,
    val isUndone: Boolean = false,
    val createdAt: Long
)

@Serializable
data class TrackFeedbackRecord(
    val id: String,
    val songId: String,
    val feedbackType: String,
    val signalStrength: Float = 1.0f,
    val context: String? = null,
    val createdAt: Long,
    val isUndone: Boolean = false
)

@Serializable
data class ResolvedTrackClassification(
    val songId: String,
    val effectiveMood: String?,
    val effectiveGenre: String?,
    val preferredContexts: List<String> = emptyList(),
    val rejectedContexts: Set<String> = emptySet(),
    val priorityLevel: ClassificationPriorityLevel,
    val explanation: String,
    val confidence: Float
)

@Serializable
data class PersonalizationAdjustment(
    val deltaScore: Float,
    val reason: String? = null,
    val isHardRejected: Boolean = false
)

@Serializable
data class LearningCenterSnapshot(
    val isPersonalizationEnabled: Boolean = true,
    val totalCorrections: Int = 0,
    val preferencesLearned: Int = 0,
    val improvedClassifications: Int = 0,
    val totalRecommendationFeedback: Int = 0,
    val positiveFeedbackCount: Int = 0,
    val negativeFeedbackCount: Int = 0,
    val recentCorrections: List<UserCorrectionRecord> = emptyList(),
    val learnedPatterns: List<LearnedPatternRecord> = emptyList(),
    val recentRecommendationFeedback: List<RecommendationFeedbackRecord> = emptyList(),
    val lastActivityAt: Long = 0L
)
