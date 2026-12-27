package com.vibra.shared.ai.repository

import com.vibra.db.VibraDatabase
import com.vibra.shared.ai.models.AnalysisStatus
import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.ClassifierSource
import com.vibra.shared.ai.models.LabelConfidence
import com.vibra.shared.ai.models.TrackClassificationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Process-wide mutex ensuring SQLDelight/SQLite writes from parallel analysis workers
 * never collide with SQLITE_BUSY on JVM JDBC ThreadLocal connections.
 */
object AiSqliteWriteLock {
    val mutex = Mutex()
}

class AiAudioRepository(
    private val db: VibraDatabase
) {
    private val queries = db.vibraDatabaseQueries
    private val json = Json { ignoreUnknownKeys = true }
    private val writeMutex get() = AiSqliteWriteLock.mutex

    suspend fun saveAudioFeatures(features: AudioFeatures) = withContext(Dispatchers.Default) {
        writeMutex.withLock {
        queries.upsertAudioFeatures(
            songId = features.songId,
            bpm = features.bpm?.toDouble(),
            tempoConfidence = features.tempoConfidence?.toDouble(),
            energy = features.energy?.toDouble(),
            loudnessDb = features.loudnessDb?.toDouble(),
            spectralCentroidHz = features.spectralCentroidHz?.toDouble(),
            spectralRolloffHz = features.spectralRolloffHz?.toDouble(),
            zeroCrossingRate = features.zeroCrossingRate?.toDouble(),
            spectralBandwidthHz = features.spectralBandwidthHz?.toDouble(),
            rhythmStrength = features.rhythmStrength?.toDouble(),
            chromaJson = if (features.chroma.isNotEmpty()) json.encodeToString(features.chroma) else null,
            instrumentalness = features.instrumentalness?.toDouble(),
            danceability = features.danceability?.toDouble(),
            acousticness = features.acousticness?.toDouble(),
            analyzedDurationMs = features.analyzedDurationMs,
            sampleRateHz = features.sampleRateHz?.toLong(),
            analysisVersion = features.analysisVersion,
            status = features.status.name,
            errorMessage = features.errorMessage,
            updatedAt = features.updatedAt
        )
        }
    }

    suspend fun getAudioFeatures(songId: String): AudioFeatures? = withContext(Dispatchers.Default) {
        queries.selectAudioFeaturesBySongId(songId).executeAsOneOrNull()?.toDomain()
    }

    suspend fun getAllAudioFeatures(): Map<String, AudioFeatures> = withContext(Dispatchers.Default) {
        queries.selectAllAudioFeatures().executeAsList().associate { it.songId to it.toDomain() }
    }

    private fun com.vibra.db.TrackAudioFeatures.toDomain(): AudioFeatures {
        val chromaList = chromaJson?.let {
            runCatching { json.decodeFromString<List<Float>>(it) }.getOrDefault(emptyList())
        }.orEmpty()
        return AudioFeatures(
            songId = songId,
            bpm = bpm?.toFloat(),
            tempoConfidence = tempoConfidence?.toFloat(),
            energy = energy?.toFloat(),
            loudnessDb = loudnessDb?.toFloat(),
            spectralCentroidHz = spectralCentroidHz?.toFloat(),
            spectralRolloffHz = spectralRolloffHz?.toFloat(),
            zeroCrossingRate = zeroCrossingRate?.toFloat(),
            spectralBandwidthHz = spectralBandwidthHz?.toFloat(),
            rhythmStrength = rhythmStrength?.toFloat(),
            chroma = chromaList,
            instrumentalness = instrumentalness?.toFloat(),
            danceability = danceability?.toFloat(),
            acousticness = acousticness?.toFloat(),
            analyzedDurationMs = analyzedDurationMs,
            sampleRateHz = sampleRateHz?.toInt(),
            analysisVersion = analysisVersion,
            status = runCatching { AnalysisStatus.valueOf(status) }.getOrDefault(AnalysisStatus.PENDING),
            errorMessage = errorMessage,
            updatedAt = updatedAt
        )
    }

    suspend fun saveClassification(result: TrackClassificationResult) = withContext(Dispatchers.Default) {
        val now = if (result.updatedAt > 0L) result.updatedAt else Clock.System.now().toEpochMilliseconds()
        writeMutex.withLock {
        db.transaction {
            val existing = queries.selectTrackClassificationBySongId(result.songId).executeAsOneOrNull()
            if (existing?.isUserOverride == 1L && !result.isUserOverride) {
                return@transaction // Never overwrite user manual corrections with auto classification
            }
            queries.upsertTrackClassification(
                songId = result.songId,
                primaryMood = result.primaryMood,
                primaryGenre = result.primaryGenre,
                confidence = result.overallConfidence.toDouble(),
                source = result.source.name,
                isUserOverride = if (result.isUserOverride) 1L else 0L,
                modelVersion = result.modelVersion,
                updatedAt = now
            )
            if (result.isUserOverride) {
                queries.deleteAllMoodsForSong(result.songId)
                queries.deleteAllGenresForSong(result.songId)
            } else {
                queries.deleteAutoMoodsForSong(result.songId)
                queries.deleteAutoGenresForSong(result.songId)
            }
            result.moods.forEach { m ->
                queries.upsertTrackMood(
                    songId = result.songId,
                    moodLabel = m.label,
                    confidence = m.confidence.toDouble(),
                    source = m.source.name,
                    isUserOverride = if (m.isUserOverride) 1L else 0L,
                    updatedAt = now
                )
            }
            result.genres.forEach { g ->
                queries.upsertTrackGenre(
                    songId = result.songId,
                    genreLabel = g.label,
                    confidence = g.confidence.toDouble(),
                    source = g.source.name,
                    isUserOverride = if (g.isUserOverride) 1L else 0L,
                    updatedAt = now
                )
            }
        }
        }
    }

    suspend fun getClassification(songId: String): TrackClassificationResult? = withContext(Dispatchers.Default) {
        val row = queries.selectTrackClassificationBySongId(songId).executeAsOneOrNull() ?: return@withContext null
        val moods = queries.selectMoodsForSong(songId).executeAsList().map {
            LabelConfidence(
                label = it.moodLabel,
                confidence = it.confidence.toFloat(),
                source = runCatching { ClassifierSource.valueOf(it.source) }.getOrDefault(ClassifierSource.METADATA),
                isUserOverride = it.isUserOverride != 0L
            )
        }
        val genres = queries.selectGenresForSong(songId).executeAsList().map {
            LabelConfidence(
                label = it.genreLabel,
                confidence = it.confidence.toFloat(),
                source = runCatching { ClassifierSource.valueOf(it.source) }.getOrDefault(ClassifierSource.METADATA),
                isUserOverride = it.isUserOverride != 0L
            )
        }
        TrackClassificationResult(
            songId = row.songId,
            moods = moods,
            genres = genres,
            primaryMood = row.primaryMood,
            primaryGenre = row.primaryGenre,
            overallConfidence = row.confidence.toFloat(),
            source = runCatching { ClassifierSource.valueOf(row.source) }.getOrDefault(ClassifierSource.METADATA),
            isUserOverride = row.isUserOverride != 0L,
            modelVersion = row.modelVersion,
            updatedAt = row.updatedAt
        )
    }

    suspend fun getAllClassifications(): Map<String, TrackClassificationResult> = withContext(Dispatchers.Default) {
        val allRows = queries.selectAllTrackClassifications().executeAsList()
        val allMoods = queries.selectAllTrackMoods().executeAsList().groupBy { it.songId }
        val allGenres = queries.selectAllTrackGenres().executeAsList().groupBy { it.songId }
        allRows.associate { row ->
            row.songId to TrackClassificationResult(
                songId = row.songId,
                moods = allMoods[row.songId].orEmpty()
                    .sortedByDescending { it.confidence }
                    .map {
                        LabelConfidence(
                            label = it.moodLabel,
                            confidence = it.confidence.toFloat(),
                            source = runCatching { ClassifierSource.valueOf(it.source) }.getOrDefault(ClassifierSource.METADATA),
                            isUserOverride = it.isUserOverride != 0L
                        )
                    },
                genres = allGenres[row.songId].orEmpty()
                    .sortedByDescending { it.confidence }
                    .map {
                        LabelConfidence(
                            label = it.genreLabel,
                            confidence = it.confidence.toFloat(),
                            source = runCatching { ClassifierSource.valueOf(it.source) }.getOrDefault(ClassifierSource.METADATA),
                            isUserOverride = it.isUserOverride != 0L
                        )
                    },
                primaryMood = row.primaryMood,
                primaryGenre = row.primaryGenre,
                overallConfidence = row.confidence.toFloat(),
                source = runCatching { ClassifierSource.valueOf(row.source) }.getOrDefault(ClassifierSource.METADATA),
                isUserOverride = row.isUserOverride != 0L,
                modelVersion = row.modelVersion,
                updatedAt = row.updatedAt
            )
        }
    }

    suspend fun clearClassificationOverrides(songId: String) = withContext(Dispatchers.Default) {
        db.transaction {
            queries.deleteAllMoodsForSong(songId)
            queries.deleteAllGenresForSong(songId)
            queries.upsertTrackClassification(
                songId = songId,
                primaryMood = null,
                primaryGenre = null,
                confidence = 0.0,
                source = ClassifierSource.HYBRID.name,
                isUserOverride = 0L,
                modelVersion = "reset",
                updatedAt = Clock.System.now().toEpochMilliseconds()
            )
        }
    }

    suspend fun recordRecommendation(songId: String, seedSongId: String?, score: Float, reason: String) =
        withContext(Dispatchers.Default) {
            queries.insertRecommendationHistory(
                id = UUID.randomUUID().toString(),
                songId = songId,
                seedSongId = seedSongId,
                score = score.toDouble(),
                reason = reason,
                outcome = null,
                recommendedAt = Clock.System.now().toEpochMilliseconds()
            )
        }

    suspend fun getRecentlyRecommendedSongIds(sinceEpochMs: Long): Set<String> = withContext(Dispatchers.Default) {
        queries.selectRecentRecommendedSongIds(sinceEpochMs).executeAsList().toSet()
    }

    suspend fun recordPlaylistGeneration(
        playlistId: String?,
        prompt: String,
        presetType: String?,
        criteriaJson: String,
        requestedDurationMs: Long?,
        actualDurationMs: Long,
        trackCount: Int
    ) = withContext(Dispatchers.Default) {
        queries.insertPlaylistGenerationHistory(
            id = UUID.randomUUID().toString(),
            playlistId = playlistId,
            prompt = prompt,
            presetType = presetType,
            criteriaJson = criteriaJson,
            requestedDurationMs = requestedDurationMs,
            actualDurationMs = actualDurationMs,
            trackCount = trackCount.toLong(),
            createdAt = Clock.System.now().toEpochMilliseconds()
        )
    }
}
