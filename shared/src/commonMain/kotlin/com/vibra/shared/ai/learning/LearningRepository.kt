package com.vibra.shared.ai.learning

import com.vibra.db.VibraDatabase
import com.vibra.shared.ai.repository.AiSqliteWriteLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class LearningRepository(
    private val db: VibraDatabase
) {
    private val queries = db.vibraDatabaseQueries
    private val lock get() = AiSqliteWriteLock.mutex

    suspend fun insertCorrection(record: UserCorrectionRecord) = withContext(Dispatchers.Default) {
        lock.withLock {
            queries.insertUserCorrection(
                id = record.id,
                songId = record.songId,
                domain = record.domain.name,
                originalValue = record.originalValue,
                correctedValue = record.correctedValue,
                playlistContext = record.playlistContext,
                feedbackType = record.feedbackType,
                explicitness = record.explicitness.toDouble(),
                weight = record.weight.toDouble(),
                source = record.source,
                supersedesId = record.supersedesId,
                isUndone = if (record.isUndone) 1L else 0L,
                createdAt = record.createdAt
            )
        }
    }

    suspend fun getAllCorrections(includeUndone: Boolean = false): List<UserCorrectionRecord> =
        withContext(Dispatchers.Default) {
            val rows = if (includeUndone) {
                queries.selectAllUserCorrections().executeAsList()
            } else {
                queries.selectActiveUserCorrections().executeAsList()
            }
            val songTitles = queries.selectAllSongs().executeAsList().associate { it.id to it.title }
            rows.map {
                UserCorrectionRecord(
                    id = it.id,
                    songId = it.songId,
                    songTitle = songTitles[it.songId].orEmpty(),
                    domain = runCatching { CorrectionDomain.valueOf(it.domain) }.getOrDefault(CorrectionDomain.PLAYLIST_CONTEXT),
                    originalValue = it.originalValue,
                    correctedValue = it.correctedValue,
                    playlistContext = it.playlistContext,
                    feedbackType = it.feedbackType,
                    explicitness = it.explicitness.toFloat(),
                    weight = it.weight.toFloat(),
                    source = it.source,
                    supersedesId = it.supersedesId,
                    isUndone = it.isUndone != 0L,
                    createdAt = it.createdAt
                )
            }
        }

    suspend fun getActiveCorrectionsForSong(songId: String): List<UserCorrectionRecord> =
        withContext(Dispatchers.Default) {
            queries.selectActiveCorrectionsForSong(songId).executeAsList().map {
                UserCorrectionRecord(
                    id = it.id,
                    songId = it.songId,
                    domain = runCatching { CorrectionDomain.valueOf(it.domain) }.getOrDefault(CorrectionDomain.PLAYLIST_CONTEXT),
                    originalValue = it.originalValue,
                    correctedValue = it.correctedValue,
                    playlistContext = it.playlistContext,
                    feedbackType = it.feedbackType,
                    explicitness = it.explicitness.toFloat(),
                    weight = it.weight.toFloat(),
                    source = it.source,
                    supersedesId = it.supersedesId,
                    isUndone = it.isUndone != 0L,
                    createdAt = it.createdAt
                )
            }
        }

    suspend fun setCorrectionUndone(id: String, undone: Boolean) = withContext(Dispatchers.Default) {
        lock.withLock { queries.markUserCorrectionUndone(if (undone) 1L else 0L, id) }
    }

    suspend fun deleteCorrection(id: String) = withContext(Dispatchers.Default) {
        lock.withLock { queries.deleteUserCorrectionById(id) }
    }

    suspend fun upsertOverride(override: TrackOverrideRecord) = withContext(Dispatchers.Default) {
        lock.withLock {
            queries.upsertTrackOverride(
                songId = override.songId,
                contextType = override.contextType,
                contextKey = override.contextKey,
                originalValue = override.originalValue,
                correctedValue = override.correctedValue,
                confidence = override.confidence.toDouble(),
                source = override.source,
                correctionId = override.correctionId,
                isActive = if (override.isActive) 1L else 0L,
                updatedAt = override.updatedAt
            )
        }
    }

    suspend fun deleteOverride(songId: String, contextType: String, contextKey: String) =
        withContext(Dispatchers.Default) {
            lock.withLock { queries.deleteTrackOverride(songId, contextType, contextKey) }
        }

    suspend fun getAllOverrides(): List<TrackOverrideRecord> = withContext(Dispatchers.Default) {
        queries.selectAllTrackOverrides().executeAsList().map {
            TrackOverrideRecord(
                songId = it.songId,
                contextType = it.contextType,
                contextKey = it.contextKey,
                originalValue = it.originalValue,
                correctedValue = it.correctedValue,
                confidence = it.confidence.toFloat(),
                source = it.source,
                correctionId = it.correctionId,
                isActive = it.isActive != 0L,
                updatedAt = it.updatedAt
            )
        }
    }

    suspend fun getOverridesForSong(songId: String): List<TrackOverrideRecord> = withContext(Dispatchers.Default) {
        queries.selectTrackOverridesForSong(songId).executeAsList().map {
            TrackOverrideRecord(
                songId = it.songId,
                contextType = it.contextType,
                contextKey = it.contextKey,
                originalValue = it.originalValue,
                correctedValue = it.correctedValue,
                confidence = it.confidence.toFloat(),
                source = it.source,
                correctionId = it.correctionId,
                isActive = it.isActive != 0L,
                updatedAt = it.updatedAt
            )
        }
    }

    suspend fun getProfile(): PreferenceProfileRecord = withContext(Dispatchers.Default) {
        queries.selectPreferenceProfile(PreferenceProfileRecord.DEFAULT_PROFILE_ID).executeAsOneOrNull()?.let {
            PreferenceProfileRecord(
                profileId = it.profileId,
                isPersonalizationEnabled = it.isPersonalizationEnabled != 0L,
                totalCorrections = it.totalCorrections.toInt(),
                totalFeedback = it.totalFeedback.toInt(),
                preferredBpmCenter = it.preferredBpmCenter?.toFloat(),
                preferredEnergyCenter = it.preferredEnergyCenter?.toFloat(),
                decayHalfLifeDays = it.decayHalfLifeDays.toFloat(),
                updatedAt = it.updatedAt
            )
        } ?: PreferenceProfileRecord()
    }

    suspend fun saveProfile(profile: PreferenceProfileRecord) = withContext(Dispatchers.Default) {
        lock.withLock {
            queries.upsertPreferenceProfile(
                profileId = profile.profileId,
                isPersonalizationEnabled = if (profile.isPersonalizationEnabled) 1L else 0L,
                totalCorrections = profile.totalCorrections.toLong(),
                totalFeedback = profile.totalFeedback.toLong(),
                preferredBpmCenter = profile.preferredBpmCenter?.toDouble(),
                preferredEnergyCenter = profile.preferredEnergyCenter?.toDouble(),
                decayHalfLifeDays = profile.decayHalfLifeDays.toDouble(),
                updatedAt = profile.updatedAt
            )
        }
    }

    suspend fun insertTrackFeedback(record: TrackFeedbackRecord) = withContext(Dispatchers.Default) {
        lock.withLock {
            queries.insertTrackFeedback(
                id = record.id,
                songId = record.songId,
                feedbackType = record.feedbackType,
                signalStrength = record.signalStrength.toDouble(),
                context = record.context,
                createdAt = record.createdAt,
                isUndone = if (record.isUndone) 1L else 0L
            )
        }
    }

    suspend fun getActiveTrackFeedback(): List<TrackFeedbackRecord> = withContext(Dispatchers.Default) {
        queries.selectActiveTrackFeedback().executeAsList().map {
            TrackFeedbackRecord(
                id = it.id,
                songId = it.songId,
                feedbackType = it.feedbackType,
                signalStrength = it.signalStrength.toFloat(),
                context = it.context,
                createdAt = it.createdAt,
                isUndone = it.isUndone != 0L
            )
        }
    }

    suspend fun insertPlaylistFeedback(record: PlaylistFeedbackRecord) = withContext(Dispatchers.Default) {
        lock.withLock {
            queries.insertPlaylistFeedback(
                id = record.id,
                playlistId = record.playlistId,
                songId = record.songId,
                playlistOrigin = record.playlistOrigin.name,
                action = record.action.name,
                originalContext = record.originalContext,
                targetContext = record.targetContext,
                weight = record.weight.toDouble(),
                isUndone = if (record.isUndone) 1L else 0L,
                createdAt = record.createdAt
            )
        }
    }

    suspend fun getActivePlaylistFeedback(): List<PlaylistFeedbackRecord> = withContext(Dispatchers.Default) {
        queries.selectActivePlaylistFeedback().executeAsList().map {
            PlaylistFeedbackRecord(
                id = it.id,
                playlistId = it.playlistId,
                songId = it.songId,
                playlistOrigin = runCatching { PlaylistOrigin.valueOf(it.playlistOrigin) }.getOrDefault(PlaylistOrigin.USER_CREATED),
                action = runCatching { PlaylistFeedbackAction.valueOf(it.action) }.getOrDefault(PlaylistFeedbackAction.MOVED_IN),
                originalContext = it.originalContext,
                targetContext = it.targetContext,
                weight = it.weight.toFloat(),
                isUndone = it.isUndone != 0L,
                createdAt = it.createdAt
            )
        }
    }

    suspend fun insertRecommendationFeedback(record: RecommendationFeedbackRecord) = withContext(Dispatchers.Default) {
        lock.withLock {
            queries.insertRecommendationFeedback(
                id = record.id,
                songId = record.songId,
                seedSongId = record.seedSongId,
                context = record.context,
                action = record.action.name,
                weight = record.weight.toDouble(),
                reasonSnapshot = record.reasonSnapshot,
                isUndone = if (record.isUndone) 1L else 0L,
                createdAt = record.createdAt
            )
        }
    }

    suspend fun getActiveRecommendationFeedback(): List<RecommendationFeedbackRecord> = withContext(Dispatchers.Default) {
        queries.selectActiveRecommendationFeedback().executeAsList().map {
            RecommendationFeedbackRecord(
                id = it.id,
                songId = it.songId,
                seedSongId = it.seedSongId,
                context = it.context,
                action = runCatching { RecommendationFeedbackAction.valueOf(it.action) }.getOrDefault(RecommendationFeedbackAction.SKIP),
                weight = it.weight.toFloat(),
                reasonSnapshot = it.reasonSnapshot,
                isUndone = it.isUndone != 0L,
                createdAt = it.createdAt
            )
        }
    }

    suspend fun getAllPatterns(): List<LearnedPatternRecord> = withContext(Dispatchers.Default) {
        queries.selectAllLearnedPatterns().executeAsList().map {
            LearnedPatternRecord(
                patternId = it.patternId,
                targetContext = it.targetContext,
                originalContext = it.originalContext,
                genreLabel = it.genreLabel,
                moodLabel = it.moodLabel,
                artistKey = it.artistKey,
                bpmCenter = it.bpmCenter?.toFloat(),
                bpmSpread = it.bpmSpread.toFloat(),
                energyCenter = it.energyCenter?.toFloat(),
                energySpread = it.energySpread.toFloat(),
                acousticCenter = it.acousticCenter?.toFloat(),
                supportCount = it.supportCount.toInt(),
                positiveWeight = it.positiveWeight.toFloat(),
                negativeWeight = it.negativeWeight.toFloat(),
                confidence = it.confidence.toFloat(),
                lastReinforcedAt = it.lastReinforcedAt,
                isUserEdited = it.isUserEdited != 0L,
                isEnabled = it.isEnabled != 0L
            )
        }
    }

    suspend fun upsertPattern(pattern: LearnedPatternRecord) = withContext(Dispatchers.Default) {
        lock.withLock {
            queries.upsertLearnedPattern(
                patternId = pattern.patternId,
                targetContext = pattern.targetContext,
                originalContext = pattern.originalContext,
                genreLabel = pattern.genreLabel,
                moodLabel = pattern.moodLabel,
                artistKey = pattern.artistKey,
                bpmCenter = pattern.bpmCenter?.toDouble(),
                bpmSpread = pattern.bpmSpread.toDouble(),
                energyCenter = pattern.energyCenter?.toDouble(),
                energySpread = pattern.energySpread.toDouble(),
                acousticCenter = pattern.acousticCenter?.toDouble(),
                supportCount = pattern.supportCount.toLong(),
                positiveWeight = pattern.positiveWeight.toDouble(),
                negativeWeight = pattern.negativeWeight.toDouble(),
                confidence = pattern.confidence.toDouble(),
                lastReinforcedAt = pattern.lastReinforcedAt,
                isUserEdited = if (pattern.isUserEdited) 1L else 0L,
                isEnabled = if (pattern.isEnabled) 1L else 0L
            )
        }
    }

    suspend fun deleteAutoPatterns() = withContext(Dispatchers.Default) {
        lock.withLock { queries.deleteAutoLearnedPatterns() }
    }

    suspend fun deletePattern(patternId: String) = withContext(Dispatchers.Default) {
        lock.withLock { queries.deleteLearnedPatternById(patternId) }
    }

    suspend fun saveGlobalPreference(key: String, type: String, weight: Float, sampleCount: Int, updatedAt: Long) =
        withContext(Dispatchers.Default) {
            lock.withLock {
                queries.upsertUserMusicPreference(key, type, weight.toDouble(), sampleCount.toLong(), updatedAt)
            }
        }

    suspend fun resetAllLearningData(preservePersonalizationFlag: Boolean = true) = withContext(Dispatchers.Default) {
        val prevEnabled = if (preservePersonalizationFlag) getProfile().isPersonalizationEnabled else true
        lock.withLock {
            db.transaction {
                queries.deleteAllTrackOverrides()
                queries.deleteAllUserCorrections()
                queries.deleteAllTrackFeedback()
                queries.deleteAllPlaylistFeedback()
                queries.deleteAllLearnedPatterns()
                queries.deleteAllRecommendationFeedback()
                queries.deleteAllUserMusicPreferences()
                queries.upsertPreferenceProfile(
                    profileId = PreferenceProfileRecord.DEFAULT_PROFILE_ID,
                    isPersonalizationEnabled = if (prevEnabled) 1L else 0L,
                    totalCorrections = 0L,
                    totalFeedback = 0L,
                    preferredBpmCenter = null,
                    preferredEnergyCenter = null,
                    decayHalfLifeDays = 60.0,
                    updatedAt = kotlinx.datetime.Clock.System.now().toEpochMilliseconds()
                )
            }
        }
    }
}
