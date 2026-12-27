package com.vibra.shared.ai.learning

import com.vibra.shared.ai.analysis.MetadataNormalizer
import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.FeedbackType
import com.vibra.shared.ai.models.TrackClassificationResult
import com.vibra.shared.ai.repository.AiAudioRepository
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.datetime.Clock
import java.util.UUID
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

data class LearningWeights(
    val explicitCorrectionWeight: Float = 1.0f,
    val teachPreferenceWeight: Float = 0.95f,
    val removalFromAiWeight: Float = -0.85f,
    val dislikeWeight: Float = -0.85f,
    val unsuitableWeight: Float = -0.80f,
    val likeWeight: Float = 0.65f,
    val acceptWeight: Float = 0.60f,
    val fullListenWeight: Float = 0.35f,
    val repeatedPlayWeight: Float = 0.45f,
    val singleSkipWeight: Float = -0.12f,
    val decayHalfLifeDays: Float = 60.0f
)

/**
 * 100% offline, incremental, self-learning personalized music intelligence engine.
 * Zero network calls, zero cloud APIs, zero external ML services.
 *
 * Priority order:
 * 1. Explicit user correction for exact track & context
 * 2. Explicit user-defined preferences (user-edited patterns)
 * 3. Learned contextual preferences (similarity-based generalization with decay)
 * 4. Audio-based DSP classification
 * 5. Default classification rules
 */
class SelfLearningEngine(
    private val learningRepository: LearningRepository,
    private val aiAudioRepository: AiAudioRepository,
    private val musicRepository: MusicRepository,
    private val weights: LearningWeights = LearningWeights()
) {

    private val _snapshot = MutableStateFlow(LearningCenterSnapshot())
    val snapshot: StateFlow<LearningCenterSnapshot> = _snapshot.asStateFlow()

    suspend fun refreshSnapshot(): LearningCenterSnapshot {
        val profile = learningRepository.getProfile()
        val corrections = learningRepository.getAllCorrections(includeUndone = false)
        val patterns = learningRepository.getAllPatterns()
        val recFb = learningRepository.getActiveRecommendationFeedback()
        val overrides = learningRepository.getAllOverrides()

        val posCount = recFb.count { it.action == RecommendationFeedbackAction.LIKE || it.action == RecommendationFeedbackAction.ACCEPT }
        val negCount = recFb.count {
            it.action == RecommendationFeedbackAction.DISLIKE || it.action == RecommendationFeedbackAction.UNSUITABLE
        }
        val latest = listOfNotNull(
            corrections.firstOrNull()?.createdAt,
            recFb.firstOrNull()?.createdAt,
            patterns.maxOfOrNull { it.lastReinforcedAt }
        ).maxOrNull() ?: profile.updatedAt

        return LearningCenterSnapshot(
            isPersonalizationEnabled = profile.isPersonalizationEnabled,
            totalCorrections = corrections.size,
            preferencesLearned = patterns.count { it.isEnabled },
            improvedClassifications = overrides.size,
            totalRecommendationFeedback = recFb.size,
            positiveFeedbackCount = posCount,
            negativeFeedbackCount = negCount,
            recentCorrections = corrections.take(30),
            learnedPatterns = patterns,
            recentRecommendationFeedback = recFb.take(30),
            lastActivityAt = latest
        ).also { _snapshot.value = it }
    }

    // ------------------------------------------------------------------
    // Phase 1 & 2: User Feedback Collection & Song-Specific Memory
    // ------------------------------------------------------------------

    /**
     * Explicit mood correction for a song (overrides automatic mood classification).
     */
    suspend fun correctMood(
        song: Song,
        correctedMood: String,
        originalMood: String? = null,
        source: String = "USER_UI"
    ): UserCorrectionRecord {
        val existingAuto = aiAudioRepository.getClassification(song.id)
        val effectiveOriginal = originalMood ?: existingAuto?.primaryMood
        return recordExplicitCorrection(
            song = song,
            domain = CorrectionDomain.MOOD,
            contextType = "MOOD",
            contextKey = "GLOBAL",
            originalValue = effectiveOriginal,
            correctedValue = correctedMood.trim(),
            playlistContext = null,
            feedbackType = "MOOD_CORRECTION",
            weight = weights.explicitCorrectionWeight,
            source = source
        )
    }

    /**
     * Explicit genre correction for a song (overrides automatic genre classification).
     */
    suspend fun correctGenre(
        song: Song,
        correctedGenre: String,
        originalGenre: String? = null,
        source: String = "USER_UI"
    ): UserCorrectionRecord {
        val existingAuto = aiAudioRepository.getClassification(song.id)
        val effectiveOriginal = originalGenre ?: existingAuto?.primaryGenre
        return recordExplicitCorrection(
            song = song,
            domain = CorrectionDomain.GENRE,
            contextType = "GENRE",
            contextKey = "GLOBAL",
            originalValue = effectiveOriginal,
            correctedValue = correctedGenre.trim(),
            playlistContext = null,
            feedbackType = "GENRE_CORRECTION",
            weight = weights.explicitCorrectionWeight,
            source = source
        )
    }

    /**
     * Explicit correction moving a song between AI/semantic playlist contexts (e.g., Study -> Gym Mode).
     */
    suspend fun moveSongBetweenPlaylists(
        song: Song,
        fromContext: String?,
        toContext: String,
        playlistId: String? = null,
        fromOrigin: PlaylistOrigin = PlaylistOrigin.AI_GENERATED,
        toOrigin: PlaylistOrigin = PlaylistOrigin.AI_GENERATED
    ): UserCorrectionRecord {
        val now = nowMs()
        learningRepository.insertPlaylistFeedback(
            PlaylistFeedbackRecord(
                id = UUID.randomUUID().toString(),
                playlistId = playlistId,
                songId = song.id,
                playlistOrigin = toOrigin,
                action = PlaylistFeedbackAction.MOVED_IN,
                originalContext = fromContext,
                targetContext = toContext,
                weight = weights.explicitCorrectionWeight,
                createdAt = now
            )
        )
        // If moved out of an AI context, record negative context fit for the source context
        if (!fromContext.isNullOrBlank() && fromOrigin == PlaylistOrigin.AI_GENERATED && !fromContext.equals(toContext, true)) {
            learningRepository.upsertOverride(
                TrackOverrideRecord(
                    songId = song.id,
                    contextType = "PLAYLIST_REJECT",
                    contextKey = fromContext,
                    originalValue = fromContext,
                    correctedValue = "MOVED_TO:$toContext",
                    confidence = 1.0f,
                    source = "USER_OVERRIDE",
                    isActive = true,
                    updatedAt = now
                )
            )
        }
        return recordExplicitCorrection(
            song = song,
            domain = CorrectionDomain.PLAYLIST_CONTEXT,
            contextType = "PLAYLIST_FIT",
            contextKey = "GLOBAL",
            originalValue = fromContext ?: aiAudioRepository.getClassification(song.id)?.primaryMood,
            correctedValue = toContext,
            playlistContext = toContext,
            feedbackType = "PLAYLIST_MOVE",
            weight = weights.explicitCorrectionWeight,
            source = "USER_MOVE"
        )
    }

    /**
     * Adding a song to a USER_CREATED personal playlist.
     * IMPORTANT: Does NOT modify AI classification unless [teachPreference] is explicitly true.
     */
    suspend fun recordUserPlaylistAdd(
        song: Song,
        playlistId: String,
        playlistName: String,
        teachPreference: Boolean = false
    ) {
        val now = nowMs()
        learningRepository.insertPlaylistFeedback(
            PlaylistFeedbackRecord(
                id = UUID.randomUUID().toString(),
                playlistId = playlistId,
                songId = song.id,
                playlistOrigin = PlaylistOrigin.USER_CREATED,
                action = if (teachPreference) PlaylistFeedbackAction.TEACH_PREFERENCE else PlaylistFeedbackAction.ADDED_TO_USER,
                targetContext = playlistName,
                weight = if (teachPreference) weights.teachPreferenceWeight else 0.25f,
                createdAt = now
            )
        )
        learningRepository.insertTrackFeedback(
            TrackFeedbackRecord(
                id = UUID.randomUUID().toString(),
                songId = song.id,
                feedbackType = FeedbackType.PLAYLIST_ADD.name,
                signalStrength = if (teachPreference) weights.teachPreferenceWeight else 0.25f,
                context = playlistName,
                createdAt = now
            )
        )
        if (teachPreference) {
            recordExplicitCorrection(
                song = song,
                domain = CorrectionDomain.PLAYLIST_CONTEXT,
                contextType = "PLAYLIST_FIT",
                contextKey = "GLOBAL",
                originalValue = aiAudioRepository.getClassification(song.id)?.primaryMood,
                correctedValue = playlistName,
                playlistContext = playlistName,
                feedbackType = "TEACH_PREFERENCE",
                weight = weights.teachPreferenceWeight,
                source = "TEACH_VIBRA"
            )
        } else {
            refreshSnapshot()
        }
    }

    /**
     * Removing a song from an AI-generated playlist.
     * Records rejection for that AI playlist context without EVER deleting the original audio file.
     */
    suspend fun recordRemovalFromAiPlaylist(
        song: Song,
        playlistId: String?,
        aiPlaylistContext: String
    ) {
        val now = nowMs()
        learningRepository.insertPlaylistFeedback(
            PlaylistFeedbackRecord(
                id = UUID.randomUUID().toString(),
                playlistId = playlistId,
                songId = song.id,
                playlistOrigin = PlaylistOrigin.AI_GENERATED,
                action = PlaylistFeedbackAction.REMOVED_FROM_AI,
                originalContext = aiPlaylistContext,
                targetContext = null,
                weight = weights.removalFromAiWeight,
                createdAt = now
            )
        )
        learningRepository.insertTrackFeedback(
            TrackFeedbackRecord(
                id = UUID.randomUUID().toString(),
                songId = song.id,
                feedbackType = FeedbackType.RECOMMENDATION_REJECT.name,
                signalStrength = weights.removalFromAiWeight,
                context = aiPlaylistContext,
                createdAt = now
            )
        )
        val corrId = UUID.randomUUID().toString()
        learningRepository.insertCorrection(
            UserCorrectionRecord(
                id = corrId,
                songId = song.id,
                domain = CorrectionDomain.PLAYLIST_CONTEXT,
                originalValue = aiPlaylistContext,
                correctedValue = "REJECTED:$aiPlaylistContext",
                playlistContext = aiPlaylistContext,
                feedbackType = "REMOVED_FROM_AI",
                explicitness = 1.0f,
                weight = weights.removalFromAiWeight,
                source = "AI_PLAYLIST_REMOVE",
                createdAt = now
            )
        )
        learningRepository.upsertOverride(
            TrackOverrideRecord(
                songId = song.id,
                contextType = "PLAYLIST_REJECT",
                contextKey = aiPlaylistContext,
                originalValue = aiPlaylistContext,
                correctedValue = "REJECTED",
                confidence = 1.0f,
                source = "AI_PLAYLIST_REMOVE",
                correctionId = corrId,
                isActive = true,
                updatedAt = now
            )
        )
        rebuildPatternsAndProfile()
        refreshSnapshot()
    }

    /**
     * Explicit feedback on a recommendation (LIKE, DISLIKE, UNSUITABLE, ACCEPT, SKIP).
     */
    suspend fun recordRecommendationFeedback(
        song: Song,
        action: RecommendationFeedbackAction,
        seedSongId: String? = null,
        context: String? = null,
        reasonSnapshot: String? = null
    ) {
        val now = nowMs()
        val weight = when (action) {
            RecommendationFeedbackAction.LIKE -> weights.likeWeight
            RecommendationFeedbackAction.ACCEPT -> weights.acceptWeight
            RecommendationFeedbackAction.DISLIKE -> weights.dislikeWeight
            RecommendationFeedbackAction.UNSUITABLE -> weights.unsuitableWeight
            RecommendationFeedbackAction.SKIP -> weights.singleSkipWeight
        }
        learningRepository.insertRecommendationFeedback(
            RecommendationFeedbackRecord(
                id = UUID.randomUUID().toString(),
                songId = song.id,
                seedSongId = seedSongId,
                context = context,
                action = action,
                weight = weight,
                reasonSnapshot = reasonSnapshot,
                createdAt = now
            )
        )
        val fbType = when (action) {
            RecommendationFeedbackAction.LIKE -> FeedbackType.FAVORITE
            RecommendationFeedbackAction.ACCEPT -> FeedbackType.RECOMMENDATION_ACCEPT
            RecommendationFeedbackAction.DISLIKE -> FeedbackType.DISLIKE
            RecommendationFeedbackAction.UNSUITABLE -> FeedbackType.RECOMMENDATION_REJECT
            RecommendationFeedbackAction.SKIP -> FeedbackType.EARLY_SKIP
        }
        learningRepository.insertTrackFeedback(
            TrackFeedbackRecord(
                id = UUID.randomUUID().toString(),
                songId = song.id,
                feedbackType = fbType.name,
                signalStrength = weight,
                context = context,
                createdAt = now
            )
        )
        if (!context.isNullOrBlank() &&
            (action == RecommendationFeedbackAction.UNSUITABLE || action == RecommendationFeedbackAction.DISLIKE)
        ) {
            learningRepository.upsertOverride(
                TrackOverrideRecord(
                    songId = song.id,
                    contextType = "PLAYLIST_REJECT",
                    contextKey = context,
                    originalValue = context,
                    correctedValue = action.name,
                    confidence = 0.9f,
                    source = "RECOMMENDATION_FEEDBACK",
                    isActive = true,
                    updatedAt = now
                )
            )
        }
        updateProfileCounters(now)
        refreshSnapshot()
    }

    /**
     * Implicit listening signal: completion >= 85% = positive; single early skip = weak negative.
     */
    suspend fun recordListeningOutcome(
        songId: String,
        completionRatio: Float,
        isRepeat: Boolean = false,
        context: String? = null
    ) {
        val now = nowMs()
        when {
            completionRatio >= 0.85f -> learningRepository.insertTrackFeedback(
                TrackFeedbackRecord(
                    id = UUID.randomUUID().toString(),
                    songId = songId,
                    feedbackType = if (isRepeat) FeedbackType.REPEATED_PLAY.name else FeedbackType.FULL_LISTEN.name,
                    signalStrength = if (isRepeat) weights.repeatedPlayWeight else weights.fullListenWeight,
                    context = context,
                    createdAt = now
                )
            )
            completionRatio < 0.25f -> learningRepository.insertTrackFeedback(
                TrackFeedbackRecord(
                    id = UUID.randomUUID().toString(),
                    songId = songId,
                    feedbackType = FeedbackType.EARLY_SKIP.name,
                    signalStrength = weights.singleSkipWeight,
                    context = context,
                    createdAt = now
                )
            )
        }
        updateProfileCounters(now)
    }

    private suspend fun recordExplicitCorrection(
        song: Song,
        domain: CorrectionDomain,
        contextType: String,
        contextKey: String,
        originalValue: String?,
        correctedValue: String,
        playlistContext: String?,
        feedbackType: String,
        weight: Float,
        source: String
    ): UserCorrectionRecord {
        val now = nowMs()
        val prevOverride = learningRepository.getOverridesForSong(song.id)
            .firstOrNull { it.contextType == contextType && it.contextKey == contextKey }

        val record = UserCorrectionRecord(
            id = UUID.randomUUID().toString(),
            songId = song.id,
            songTitle = song.title,
            domain = domain,
            originalValue = originalValue ?: prevOverride?.originalValue,
            correctedValue = correctedValue,
            playlistContext = playlistContext,
            feedbackType = feedbackType,
            explicitness = 1.0f,
            weight = weight,
            source = source,
            supersedesId = prevOverride?.correctionId,
            isUndone = false,
            createdAt = now
        )
        learningRepository.insertCorrection(record)

        // Exact track override always reflects the latest correction
        learningRepository.upsertOverride(
            TrackOverrideRecord(
                songId = song.id,
                contextType = contextType,
                contextKey = contextKey,
                originalValue = record.originalValue,
                correctedValue = correctedValue,
                confidence = 1.0f,
                source = "USER_OVERRIDE",
                correctionId = record.id,
                isActive = true,
                updatedAt = now
            )
        )

        // Incrementally rebuild learned patterns & profile from active corrections
        rebuildPatternsAndProfile()
        refreshSnapshot()
        return record
    }

    // ------------------------------------------------------------------
    // Phase 3, 4 & 5: Priority Resolution & Similarity-Based Learning
    // ------------------------------------------------------------------

    /**
     * Resolves a song's effective classification obeying the strict 5-tier priority order:
     * 1. Explicit track override
     * 2. Explicit user-defined preference (user-edited pattern)
     * 3. Learned contextual preference (similarity-weighted auto pattern)
     * 4. Audio DSP classification
     * 5. Default rule
     */
    suspend fun resolveClassification(
        song: Song,
        autoClassification: TrackClassificationResult? = null,
        audioFeatures: AudioFeatures? = null,
        contextName: String? = null
    ): ResolvedTrackClassification {
        val profile = learningRepository.getProfile()
        val autoCls = autoClassification ?: aiAudioRepository.getClassification(song.id)
        val feat = audioFeatures ?: aiAudioRepository.getAudioFeatures(song.id)

        // When personalization is disabled, bypass tiers 1-3 cleanly while keeping corrections stored
        if (!profile.isPersonalizationEnabled) {
            return ResolvedTrackClassification(
                songId = song.id,
                effectiveMood = autoCls?.primaryMood,
                effectiveGenre = autoCls?.primaryGenre,
                priorityLevel = if (autoCls?.primaryMood != null) ClassificationPriorityLevel.AUDIO_DSP else ClassificationPriorityLevel.DEFAULT_RULE,
                explanation = if (autoCls?.primaryMood != null) "Personalization disabled — using audio feature analysis" else "Personalization disabled — using default rule",
                confidence = autoCls?.overallConfidence ?: 0.2f
            )
        }

        val overrides = learningRepository.getOverridesForSong(song.id)
        val moodOverride = overrides.firstOrNull { it.contextType == "MOOD" && it.contextKey == "GLOBAL" }
        val genreOverride = overrides.firstOrNull { it.contextType == "GENRE" && it.contextKey == "GLOBAL" }
        val fitOverride = overrides.firstOrNull { it.contextType == "PLAYLIST_FIT" && it.contextKey == "GLOBAL" }
        val rejects = overrides.filter { it.contextType == "PLAYLIST_REJECT" }.map { it.contextKey }.toSet()

        // Tier 1: Explicit user override for exact track
        if (moodOverride != null || genreOverride != null || fitOverride != null) {
            val preferred = listOfNotNull(fitOverride?.correctedValue)
            return ResolvedTrackClassification(
                songId = song.id,
                effectiveMood = moodOverride?.correctedValue ?: autoCls?.primaryMood,
                effectiveGenre = genreOverride?.correctedValue ?: autoCls?.primaryGenre,
                preferredContexts = preferred,
                rejectedContexts = rejects,
                priorityLevel = ClassificationPriorityLevel.EXPLICIT_TRACK_OVERRIDE,
                explanation = buildString {
                    append("Using your explicit correction")
                    fitOverride?.let { append(" (moved to ${it.correctedValue})") }
                    moodOverride?.let { append(" (mood: ${it.correctedValue})") }
                    genreOverride?.let { append(" (genre: ${it.correctedValue})") }
                },
                confidence = 1.0f
            )
        }

        // Tier 2 & 3: Explicit user-edited patterns, then auto-learned patterns (similarity-gated!)
        val patterns = learningRepository.getAllPatterns().filter { it.isEnabled }
        val now = nowMs()
        val matchedUserPatterns = patterns.filter { it.isUserEdited }
            .mapNotNull { pat ->
                val sim = patternSimilarity(song, feat, autoCls, pat)
                if (sim >= 0.55f) pat to (sim * pat.confidence.coerceAtLeast(0.8f)) else null
            }
            .sortedByDescending { it.second }

        if (matchedUserPatterns.isNotEmpty()) {
            val best = matchedUserPatterns.first()
            return ResolvedTrackClassification(
                songId = song.id,
                effectiveMood = best.first.moodLabel ?: autoCls?.primaryMood,
                effectiveGenre = best.first.genreLabel ?: autoCls?.primaryGenre,
                preferredContexts = matchedUserPatterns.map { it.first.targetContext }.distinct(),
                rejectedContexts = rejects,
                priorityLevel = ClassificationPriorityLevel.EXPLICIT_USER_PREFERENCE,
                explanation = "Matches your edited preference for ${best.first.targetContext}",
                confidence = best.second.coerceIn(0f, 1f)
            )
        }

        val matchedLearned = patterns.filter { !it.isUserEdited }
            .mapNotNull { pat ->
                if (!contextName.isNullOrBlank() && !pat.targetContext.equals(contextName, true)) return@mapNotNull null
                val sim = patternSimilarity(song, feat, autoCls, pat)
                val decay = decayFactor(pat.lastReinforcedAt, now, profile.decayHalfLifeDays)
                val score = sim * pat.confidence * decay
                if (sim >= 0.58f && score >= 0.25f) pat to score else null
            }
            .sortedByDescending { it.second }

        if (matchedLearned.isNotEmpty()) {
            val best = matchedLearned.first()
            return ResolvedTrackClassification(
                songId = song.id,
                effectiveMood = autoCls?.primaryMood,
                effectiveGenre = autoCls?.primaryGenre,
                preferredContexts = matchedLearned.map { it.first.targetContext }.distinct(),
                rejectedContexts = rejects,
                priorityLevel = ClassificationPriorityLevel.LEARNED_CONTEXT_PATTERN,
                explanation = "Matches your learned preference for ${best.first.targetContext} (similar to ${best.first.supportCount} corrected track${if (best.first.supportCount == 1) "" else "s"})",
                confidence = best.second.coerceIn(0f, 1f)
            )
        }

        // Tier 4 & 5: Audio DSP or default rule
        return ResolvedTrackClassification(
            songId = song.id,
            effectiveMood = autoCls?.primaryMood,
            effectiveGenre = autoCls?.primaryGenre,
            rejectedContexts = rejects,
            priorityLevel = if (autoCls?.primaryMood != null) ClassificationPriorityLevel.AUDIO_DSP else ClassificationPriorityLevel.DEFAULT_RULE,
            explanation = if (autoCls?.primaryMood != null) "Classified from audio features" else "Default classification rule",
            confidence = autoCls?.overallConfidence ?: 0.2f
        )
    }

    /**
     * Computes incremental personalization score adjustment for a song within an optional
     * playlist or recommendation context.
     */
    suspend fun scorePersonalization(
        song: Song,
        context: String? = null,
        audioFeatures: AudioFeatures? = null,
        autoClassification: TrackClassificationResult? = null
    ): PersonalizationAdjustment {
        val profile = learningRepository.getProfile()
        if (!profile.isPersonalizationEnabled) return PersonalizationAdjustment(0f)

        val now = nowMs()
        val halfLife = profile.decayHalfLifeDays
        val feat = audioFeatures ?: aiAudioRepository.getAudioFeatures(song.id)
        val cls = autoClassification ?: aiAudioRepository.getClassification(song.id)
        val overrides = learningRepository.getOverridesForSong(song.id)

        // Exact rejection for this context
        if (!context.isNullOrBlank() &&
            overrides.any { it.contextType == "PLAYLIST_REJECT" && it.contextKey.equals(context, true) }
        ) {
            return PersonalizationAdjustment(
                deltaScore = -1.0f,
                reason = "Excluded because you removed or rejected this track for $context",
                isHardRejected = true
            )
        }

        var delta = 0f
        val reasons = mutableListOf<String>()

        // Exact playlist-fit correction (strong exact-track memory = +0.55)
        val exactFit = overrides.firstOrNull { it.contextType == "PLAYLIST_FIT" && it.contextKey == "GLOBAL" }
        if (exactFit != null && !context.isNullOrBlank() && exactFit.correctedValue.equals(context, true)) {
            delta += 0.55f
            reasons += "you moved this track to ${exactFit.correctedValue}"
        }

        // Learned pattern similarity generalization (moderate for 1 correction, stronger when repeated)
        val patterns = learningRepository.getAllPatterns().filter { it.isEnabled }
        val relevantPatterns = if (!context.isNullOrBlank()) {
            patterns.filter { it.targetContext.equals(context, true) }
        } else {
            patterns
        }
        var bestPatternBoost = 0f
        var bestPatternDesc: String? = null
        for (pat in relevantPatterns) {
            val sim = patternSimilarity(song, feat, cls, pat)
            if (sim < 0.55f) continue
            val decay = decayFactor(pat.lastReinforcedAt, now, halfLife)
            val supportFactor = (0.35f + 0.14f * (pat.supportCount - 1).coerceAtLeast(0)).coerceAtMost(0.80f)
            val boost = sim * pat.confidence * decay * supportFactor * if (pat.isUserEdited) 1.15f else 1.0f
            if (boost > bestPatternBoost) {
                bestPatternBoost = boost
                val genrePart = pat.genreLabel?.let { "$it " }.orEmpty()
                val energyPart = pat.energyCenter?.let {
                    if (it >= 0.65f) "high-energy " else if (it <= 0.45f) "calm " else ""
                }.orEmpty()
                bestPatternDesc = "you frequently select ${energyPart}${genrePart}tracks for ${pat.targetContext}"
            }
        }
        if (bestPatternBoost >= 0.08f) {
            delta += bestPatternBoost.coerceAtMost(0.45f)
            bestPatternDesc?.let { reasons += it }
        }

        // Explicit recommendation feedback & implicit track feedback (with time decay)
        val recFb = learningRepository.getActiveRecommendationFeedback()
            .filter { it.songId == song.id }
        var explicitDislike = false
        for (fb in recFb) {
            val d = decayFactor(fb.createdAt, now, halfLife)
            delta += fb.weight * d * 0.35f
            if (fb.action == RecommendationFeedbackAction.DISLIKE) explicitDislike = true
        }
        if (explicitDislike) {
            reasons += "marked disliked previously"
        }

        // Repeated skips only accumulate gently (1 skip = -0.12 * 0.35 = -0.042, not a permanent ban)
        val skips = learningRepository.getActiveTrackFeedback()
            .filter { it.songId == song.id && it.feedbackType == FeedbackType.EARLY_SKIP.name }
        if (skips.size >= 2) {
            val skipPenalty = skips.sumOf { (it.signalStrength * decayFactor(it.createdAt, now, halfLife)).toDouble() }.toFloat()
            delta += (skipPenalty * 0.30f).coerceAtLeast(-0.35f)
        }

        return PersonalizationAdjustment(
            deltaScore = delta.coerceIn(-1.0f, 0.75f),
            reason = reasons.firstOrNull()?.replaceFirstChar { it.uppercase() },
            isHardRejected = false
        )
    }

    /**
     * Rebuilds auto-learned patterns & profile stats cleanly from all active (non-undone) corrections.
     * Guarantees Undo, Remove, and Repeated Corrections remain 100% consistent.
     */
    suspend fun rebuildPatternsAndProfile() {
        val now = nowMs()
        val songs = musicRepository.observeAllSongs().first().associateBy { it.id }
        val features = aiAudioRepository.getAllAudioFeatures()
        val classes = aiAudioRepository.getAllClassifications()
        val activeCorrections = learningRepository.getAllCorrections(includeUndone = false)
        val recFb = learningRepository.getActiveRecommendationFeedback()

        learningRepository.deleteAutoPatterns()

        // Group positive playlist-context corrections by (targetContext, primaryGenre ?: "ANY")
        val positiveMoves = activeCorrections.filter {
            it.domain == CorrectionDomain.PLAYLIST_CONTEXT &&
                it.weight > 0f &&
                !it.correctedValue.startsWith("REJECTED:")
        }

        data class Accum(
            val targetContext: String,
            var originalContext: String? = null,
            val genreLabel: String?,
            val bpms: MutableList<Float> = mutableListOf(),
            val energies: MutableList<Float> = mutableListOf(),
            val acoustics: MutableList<Float> = mutableListOf(),
            val moods: MutableList<String> = mutableListOf(),
            var count: Int = 0,
            var posWeight: Float = 0f,
            var lastAt: Long = 0L
        )

        val buckets = linkedMapOf<String, Accum>()
        for (corr in positiveMoves) {
            val song = songs[corr.songId] ?: continue
            val feat = features[corr.songId]
            val cls = classes[corr.songId]
            val genre = cls?.primaryGenre ?: song.genre?.takeIf { it.isNotBlank() }
            val key = "${corr.correctedValue.lowercase()}|${genre?.lowercase() ?: "any"}"
            val acc = buckets.getOrPut(key) {
                Accum(
                    targetContext = corr.correctedValue,
                    originalContext = corr.originalValue,
                    genreLabel = genre
                )
            }
            feat?.bpm?.let { acc.bpms += it }
            feat?.energy?.let { acc.energies += it }
            feat?.acousticness?.let { acc.acoustics += it }
            cls?.primaryMood?.let { acc.moods += it }
            acc.count++
            acc.posWeight += corr.weight
            if (corr.createdAt > acc.lastAt) acc.lastAt = corr.createdAt
        }

        val allBpm = mutableListOf<Float>()
        val allEnergy = mutableListOf<Float>()
        buckets.forEach { (key, acc) ->
            val bpmCenter = acc.bpms.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            val energyCenter = acc.energies.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            val acousticCenter = acc.acoustics.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            bpmCenter?.let { allBpm += it }
            energyCenter?.let { allEnergy += it }
            val topMood = acc.moods.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            val confidence = (1.0 - exp(-acc.count / 2.2)).toFloat().coerceIn(0.25f, 0.96f)
            val patternId = "pat_${MetadataNormalizer.stableEntityId("ctx", key)}"
            learningRepository.upsertPattern(
                LearnedPatternRecord(
                    patternId = patternId,
                    targetContext = acc.targetContext,
                    originalContext = acc.originalContext,
                    genreLabel = acc.genreLabel,
                    moodLabel = topMood,
                    artistKey = null,
                    bpmCenter = bpmCenter,
                    bpmSpread = 24.0f,
                    energyCenter = energyCenter,
                    energySpread = 0.22f,
                    acousticCenter = acousticCenter,
                    supportCount = acc.count,
                    positiveWeight = acc.posWeight,
                    negativeWeight = 0f,
                    confidence = confidence,
                    lastReinforcedAt = acc.lastAt,
                    isUserEdited = false,
                    isEnabled = true
                )
            )
            // Mirror genre affinity into existing UserMusicPreferences table
            if (acc.genreLabel != null) {
                learningRepository.saveGlobalPreference(
                    key = "genre:${acc.genreLabel.lowercase()}",
                    type = "GENRE",
                    weight = confidence,
                    sampleCount = acc.count,
                    updatedAt = acc.lastAt
                )
            }
        }

        val prev = learningRepository.getProfile()
        learningRepository.saveProfile(
            prev.copy(
                totalCorrections = activeCorrections.size,
                totalFeedback = recFb.size,
                preferredBpmCenter = allBpm.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
                preferredEnergyCenter = allEnergy.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
                updatedAt = now
            )
        )
    }

    /**
     * Audio-similarity-gated pattern matcher: NEVER generalizes blindly to unrelated songs.
     */
    private fun patternSimilarity(
        song: Song,
        feat: AudioFeatures?,
        cls: TrackClassificationResult?,
        pattern: LearnedPatternRecord
    ): Float {
        var scoreSum = 0f
        var weightSum = 0f

        if (feat?.energy != null && pattern.energyCenter != null) {
            val d = abs(feat.energy - pattern.energyCenter) / pattern.energySpread.coerceAtLeast(0.08f)
            val sim = exp(-0.5 * d * d).toFloat()
            scoreSum += sim * 0.40f
            weightSum += 0.40f
        }
        if (feat?.bpm != null && pattern.bpmCenter != null) {
            val directDiff = abs(feat.bpm - pattern.bpmCenter)
            val octDiff = minOf(abs(feat.bpm - pattern.bpmCenter * 2f), abs(feat.bpm * 2f - pattern.bpmCenter))
            val bestDiff = minOf(directDiff, octDiff)
            val d = bestDiff / pattern.bpmSpread.coerceAtLeast(8f)
            val sim = exp(-0.5 * d * d).toFloat()
            scoreSum += sim * 0.30f
            weightSum += 0.30f
        }
        if (feat?.acousticness != null && pattern.acousticCenter != null) {
            val d = abs(feat.acousticness - pattern.acousticCenter) / 0.25f
            val sim = exp(-0.5 * d * d).toFloat()
            scoreSum += sim * 0.15f
            weightSum += 0.15f
        }
        if (!pattern.genreLabel.isNullOrBlank()) {
            val songGenre = cls?.primaryGenre ?: song.genre
            val gMatch = if (songGenre != null && songGenre.equals(pattern.genreLabel, true)) 1f else 0.15f
            scoreSum += gMatch * 0.15f
            weightSum += 0.15f
        }
        return if (weightSum > 0f) (scoreSum / weightSum).coerceIn(0f, 1f) else 0f
    }

    // ------------------------------------------------------------------
    // Undo, Edit, Reset & Toggle Controls
    // ------------------------------------------------------------------

    suspend fun undoCorrection(correctionId: String) {
        val all = learningRepository.getAllCorrections(includeUndone = true)
        val target = all.firstOrNull { it.id == correctionId } ?: return
        learningRepository.setCorrectionUndone(correctionId, true)
        recomputeOverrideForSong(target.songId, target.domain, target.playlistContext)
        rebuildPatternsAndProfile()
        refreshSnapshot()
    }

    suspend fun undoLastCorrection(): UserCorrectionRecord? {
        val latest = learningRepository.getAllCorrections(includeUndone = false).firstOrNull() ?: return null
        undoCorrection(latest.id)
        return latest
    }

    suspend fun removeCorrection(correctionId: String) {
        val all = learningRepository.getAllCorrections(includeUndone = true)
        val target = all.firstOrNull { it.id == correctionId } ?: return
        learningRepository.deleteCorrection(correctionId)
        recomputeOverrideForSong(target.songId, target.domain, target.playlistContext)
        rebuildPatternsAndProfile()
        refreshSnapshot()
    }

    private suspend fun recomputeOverrideForSong(
        songId: String,
        domain: CorrectionDomain,
        playlistContext: String?
    ) {
        val active = learningRepository.getActiveCorrectionsForSong(songId)
        when (domain) {
            CorrectionDomain.MOOD -> {
                val latest = active.firstOrNull { it.domain == CorrectionDomain.MOOD }
                if (latest == null) learningRepository.deleteOverride(songId, "MOOD", "GLOBAL")
                else learningRepository.upsertOverride(
                    TrackOverrideRecord(songId, "MOOD", "GLOBAL", latest.originalValue, latest.correctedValue, 1.0f, "USER_OVERRIDE", latest.id, true, latest.createdAt)
                )
            }
            CorrectionDomain.GENRE -> {
                val latest = active.firstOrNull { it.domain == CorrectionDomain.GENRE }
                if (latest == null) learningRepository.deleteOverride(songId, "GENRE", "GLOBAL")
                else learningRepository.upsertOverride(
                    TrackOverrideRecord(songId, "GENRE", "GLOBAL", latest.originalValue, latest.correctedValue, 1.0f, "USER_OVERRIDE", latest.id, true, latest.createdAt)
                )
            }
            CorrectionDomain.PLAYLIST_CONTEXT -> {
                val latestFit = active.firstOrNull { it.domain == CorrectionDomain.PLAYLIST_CONTEXT && it.weight > 0f && !it.correctedValue.startsWith("REJECTED:") }
                if (latestFit == null) learningRepository.deleteOverride(songId, "PLAYLIST_FIT", "GLOBAL")
                else learningRepository.upsertOverride(
                    TrackOverrideRecord(songId, "PLAYLIST_FIT", "GLOBAL", latestFit.originalValue, latestFit.correctedValue, 1.0f, "USER_OVERRIDE", latestFit.id, true, latestFit.createdAt)
                )
                if (!playlistContext.isNullOrBlank()) {
                    val latestReject = active.firstOrNull {
                        it.domain == CorrectionDomain.PLAYLIST_CONTEXT &&
                            it.correctedValue == "REJECTED:$playlistContext"
                    }
                    if (latestReject == null) learningRepository.deleteOverride(songId, "PLAYLIST_REJECT", playlistContext)
                }
            }
            CorrectionDomain.CHARACTERISTICS -> {}
        }
    }

    suspend fun editLearnedPattern(
        patternId: String,
        targetContext: String,
        bpmCenter: Float?,
        energyCenter: Float?,
        enabled: Boolean
    ) {
        val existing = learningRepository.getAllPatterns().firstOrNull { it.patternId == patternId } ?: return
        learningRepository.upsertPattern(
            existing.copy(
                targetContext = targetContext.trim(),
                bpmCenter = bpmCenter,
                energyCenter = energyCenter,
                isUserEdited = true,
                isEnabled = enabled,
                lastReinforcedAt = nowMs()
            )
        )
        refreshSnapshot()
    }

    suspend fun togglePatternEnabled(patternId: String, enabled: Boolean) {
        val existing = learningRepository.getAllPatterns().firstOrNull { it.patternId == patternId } ?: return
        learningRepository.upsertPattern(existing.copy(isEnabled = enabled, isUserEdited = true))
        refreshSnapshot()
    }

    suspend fun deleteLearnedPattern(patternId: String) {
        learningRepository.deletePattern(patternId)
        refreshSnapshot()
    }

    suspend fun setPersonalizationEnabled(enabled: Boolean) {
        val prev = learningRepository.getProfile()
        learningRepository.saveProfile(prev.copy(isPersonalizationEnabled = enabled, updatedAt = nowMs()))
        refreshSnapshot()
    }

    suspend fun resetLearningProfile() {
        learningRepository.resetAllLearningData(preservePersonalizationFlag = true)
        refreshSnapshot()
    }

    private suspend fun updateProfileCounters(now: Long) {
        val prev = learningRepository.getProfile()
        val corrCount = learningRepository.getAllCorrections(false).size
        val fbCount = learningRepository.getActiveRecommendationFeedback().size
        learningRepository.saveProfile(prev.copy(totalCorrections = corrCount, totalFeedback = fbCount, updatedAt = now))
    }

    private fun decayFactor(eventTimeMs: Long, nowMs: Long, halfLifeDays: Float): Float {
        if (eventTimeMs <= 0L || nowMs <= eventTimeMs) return 1.0f
        val ageDays = (nowMs - eventTimeMs) / 86_400_000.0
        val hl = halfLifeDays.coerceAtLeast(1f).toDouble()
        return exp(-ageDays * ln(2.0) / hl).toFloat().coerceIn(0.10f, 1.0f)
    }

    private fun nowMs(): Long = Clock.System.now().toEpochMilliseconds()
}
