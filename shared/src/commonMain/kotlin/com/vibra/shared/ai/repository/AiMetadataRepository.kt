package com.vibra.shared.ai.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.vibra.db.VibraDatabase
import com.vibra.shared.ai.analysis.MetadataNormalizer
import com.vibra.shared.ai.models.AnalysisStage
import com.vibra.shared.ai.models.AnalysisStatus
import com.vibra.shared.ai.models.ModelVersionInfo
import com.vibra.shared.ai.models.NormalizedTrackMetadata
import com.vibra.shared.ai.models.StageStatusSummary
import com.vibra.shared.ai.models.TrackAnalysisState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock

class AiMetadataRepository(
    private val db: VibraDatabase
) {
    private val queries = db.vibraDatabaseQueries
    private val writeMutex get() = AiSqliteWriteLock.mutex

    suspend fun saveNormalizedMetadata(metadata: NormalizedTrackMetadata) = withContext(Dispatchers.Default) {
        val artistId = MetadataNormalizer.stableEntityId("artist", metadata.normalizedArtist)
        val albumId = MetadataNormalizer.stableEntityId("album", "${metadata.normalizedAlbum}_$artistId")
        writeMutex.withLock {
        db.transaction {
            queries.upsertArtist(artistId, metadata.artistName, metadata.artworkUri)
            queries.upsertAlbum(albumId, metadata.albumTitle, artistId, metadata.year?.toLong(), metadata.artworkUri)
            queries.updateSongMetadataAnalysis(
                title = metadata.title,
                artistId = artistId,
                artistName = metadata.artistName,
                albumId = albumId,
                albumTitle = metadata.albumTitle,
                durationMs = metadata.durationMs,
                genre = metadata.genre,
                year = metadata.year?.toLong(),
                artworkUri = metadata.artworkUri,
                mimeType = metadata.mimeType,
                trackNumber = metadata.trackNumber?.toLong(),
                fileSizeBytes = metadata.fileSizeBytes,
                bitrateKbps = metadata.bitrateKbps?.toLong(),
                audioFormat = metadata.audioFormat,
                fileFingerprint = metadata.fileFingerprint,
                lastModifiedMs = metadata.lastModifiedMs,
                isAvailable = if (metadata.isAvailable) 1L else 0L,
                normalizedTitle = metadata.normalizedTitle,
                normalizedArtist = metadata.normalizedArtist,
                normalizedAlbum = metadata.normalizedAlbum,
                metadataQuality = metadata.metadataQualityScore.toDouble(),
                id = metadata.songId
            )
        }
        }
    }

    suspend fun updateAvailability(songId: String, isAvailable: Boolean) = withContext(Dispatchers.Default) {
        writeMutex.withLock {
            queries.updateSongAvailability(if (isAvailable) 1L else 0L, songId)
        }
    }

    suspend fun getAnalysisState(songId: String, stage: AnalysisStage): TrackAnalysisState? =
        withContext(Dispatchers.Default) {
            queries.selectAnalysisStatusForSongStage(songId, stage.name).executeAsOneOrNull()?.let { row ->
                TrackAnalysisState(
                    songId = row.songId,
                    stage = stage,
                    status = runCatching { AnalysisStatus.valueOf(row.status) }.getOrDefault(AnalysisStatus.PENDING),
                    fileFingerprint = row.fileFingerprint,
                    lastModifiedMs = row.lastModifiedMs,
                    analysisVersion = row.analysisVersion,
                    retryCount = row.retryCount.toInt(),
                    errorMessage = row.errorMessage,
                    updatedAt = row.updatedAt
                )
            }
        }

    suspend fun upsertAnalysisState(state: TrackAnalysisState) = withContext(Dispatchers.Default) {
        writeMutex.withLock {
            queries.upsertAnalysisStatus(
                songId = state.songId,
                stage = state.stage.name,
                status = state.status.name,
                fileFingerprint = state.fileFingerprint,
                lastModifiedMs = state.lastModifiedMs,
                analysisVersion = state.analysisVersion,
                retryCount = state.retryCount.toLong(),
                errorMessage = state.errorMessage,
                updatedAt = state.updatedAt
            )
        }
    }

    suspend fun isTrackUnchanged(
        songId: String,
        stage: AnalysisStage,
        currentFingerprint: String?,
        currentLastModifiedMs: Long?,
        analysisVersion: String
    ): Boolean = withContext(Dispatchers.Default) {
        val prev = getAnalysisState(songId, stage) ?: return@withContext false
        if (prev.status != AnalysisStatus.COMPLETED) return@withContext false
        if (prev.analysisVersion != analysisVersion) return@withContext false
        val fingerprintMatch = !currentFingerprint.isNullOrBlank() && prev.fileFingerprint == currentFingerprint
        val modifiedMatch = currentLastModifiedMs != null &&
            currentLastModifiedMs > 0L &&
            prev.lastModifiedMs == currentLastModifiedMs
        fingerprintMatch || modifiedMatch
    }

    fun observeStageSummary(stage: AnalysisStage): Flow<StageStatusSummary> {
        return queries.countAnalysisStatusByStage(stage.name)
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { rows ->
                var pending = 0
                var analyzing = 0
                var completed = 0
                var failed = 0
                var unavailable = 0
                var skipped = 0
                for (row in rows) {
                    val c = row.cnt.toInt()
                    when (runCatching { AnalysisStatus.valueOf(row.status) }.getOrNull()) {
                        AnalysisStatus.PENDING -> pending += c
                        AnalysisStatus.ANALYZING -> analyzing += c
                        AnalysisStatus.COMPLETED -> completed += c
                        AnalysisStatus.FAILED -> failed += c
                        AnalysisStatus.UNAVAILABLE -> unavailable += c
                        AnalysisStatus.SKIPPED -> skipped += c
                        null -> {}
                    }
                }
                StageStatusSummary(
                    stage = stage,
                    pendingCount = pending,
                    analyzingCount = analyzing,
                    completedCount = completed,
                    failedCount = failed,
                    unavailableCount = unavailable,
                    skippedCount = skipped
                )
            }
    }

    suspend fun registerModelVersion(info: ModelVersionInfo) = withContext(Dispatchers.Default) {
        queries.upsertModelVersion(
            id = info.id,
            component = info.component,
            version = info.version,
            source = info.source,
            license = info.license,
            inputFormat = info.inputFormat,
            supportedPlatforms = info.supportedPlatforms,
            isEnabled = if (info.isEnabled) 1L else 0L,
            registeredAt = info.registeredAt
        )
    }

    suspend fun getRegisteredModels(): List<ModelVersionInfo> = withContext(Dispatchers.Default) {
        queries.selectAllModelVersions().executeAsList().map {
            ModelVersionInfo(
                id = it.id,
                component = it.component,
                version = it.version,
                source = it.source,
                license = it.license,
                inputFormat = it.inputFormat,
                supportedPlatforms = it.supportedPlatforms,
                isEnabled = it.isEnabled != 0L,
                registeredAt = it.registeredAt
            )
        }
    }

    suspend fun registerDefaultMetadataAnalyzer() {
        val now = Clock.System.now().toEpochMilliseconds()
        registerModelVersion(
            ModelVersionInfo(
                id = "vibra-metadata-v1",
                component = "MetadataNormalizer + FileFingerprint + DuplicateDetector",
                version = METADATA_ANALYSIS_VERSION,
                source = "First-party VIBRA deterministic pipeline",
                license = "Project internal (no third-party ML weights)",
                inputFormat = "Song metadata + head/mid/tail 64KB file chunks",
                supportedPlatforms = "Android, Windows (JVM)",
                isEnabled = true,
                registeredAt = now
            )
        )
    }

    companion object {
        const val METADATA_ANALYSIS_VERSION = "1.0.0"
    }
}
