package com.vibra.shared.ai.analysis

import com.vibra.shared.ai.models.AnalysisProgress
import com.vibra.shared.ai.models.AnalysisStage
import com.vibra.shared.ai.models.AnalysisStatus
import com.vibra.shared.ai.models.DuplicateGroup
import com.vibra.shared.ai.models.StageStatusSummary
import com.vibra.shared.ai.models.TrackAnalysisState
import com.vibra.shared.ai.repository.AiMetadataRepository
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.Clock
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Stage 1 implementation of [MusicAnalysisEngine]:
 * Performs incremental, bounded-concurrency metadata normalization, fingerprinting,
 * availability checking, and duplicate detection.
 *
 * Honest scope: AUDIO_FEATURES and CLASSIFICATION stages return a clean error note until
 * Stages 2 and 3 implement real extraction and classification pipelines.
 */
class MetadataAnalysisEngine(
    private val musicRepository: MusicRepository,
    private val aiMetadataRepository: AiMetadataRepository,
    private val metadataReader: PlatformMetadataReader,
    private val themeRepository: ThemeRepository,
    private val maxConcurrency: Int = 2
) : MusicAnalysisEngine {

    private val _progress = MutableStateFlow(AnalysisProgress())
    override val progress: StateFlow<AnalysisProgress> = _progress.asStateFlow()

    private val pausedFlow = MutableStateFlow(false)
    private val cancelRequested = AtomicBoolean(false)

    override fun observeStageSummary(stage: AnalysisStage): Flow<StageStatusSummary> {
        return aiMetadataRepository.observeStageSummary(stage)
    }

    override suspend fun analyzeLibrary(
        stage: AnalysisStage,
        forceReanalyze: Boolean
    ): AnalysisProgress {
        val songs = musicRepository.observeAllSongs().first()
        return analyzeSongs(songs, stage, forceReanalyze)
    }

    override suspend fun analyzeSongs(
        songs: List<Song>,
        stage: AnalysisStage,
        forceReanalyze: Boolean
    ): AnalysisProgress {
        val aiEnabled = themeRepository.getSetting("ai_enabled")?.toBooleanStrictOrNull() ?: true
        if (!aiEnabled) {
            return AnalysisProgress(
                stage = stage,
                isRunning = false,
                totalCount = songs.size,
                skippedCount = songs.size,
                lastError = "AI analysis is disabled in Settings"
            ).also { _progress.value = it }
        }

        if (stage != AnalysisStage.METADATA) {
            return AnalysisProgress(
                stage = stage,
                isRunning = false,
                totalCount = songs.size,
                lastError = "Stage $stage is not implemented yet (scheduled for subsequent stage)"
            ).also { _progress.value = it }
        }

        cancelRequested.set(false)
        pausedFlow.value = false
        aiMetadataRepository.registerDefaultMetadataAnalyzer()

        val total = songs.size
        val processed = AtomicInteger(0)
        val completed = AtomicInteger(0)
        val skipped = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val unavailable = AtomicInteger(0)

        _progress.value = AnalysisProgress(
            stage = stage,
            isRunning = true,
            totalCount = total
        )

        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 4))

        try {
            coroutineScope {
                songs.map { song ->
                    async(Dispatchers.Default) {
                        waitIfPausedOrThrowCancelled()
                        semaphore.withPermit {
                            waitIfPausedOrThrowCancelled()
                            _progress.update { it.copy(currentTrackTitle = song.title) }
                            processSingleSongMetadata(
                                song = song,
                                forceReanalyze = forceReanalyze,
                                completed = completed,
                                skipped = skipped,
                                failed = failed,
                                unavailable = unavailable
                            )
                            val p = processed.incrementAndGet()
                            _progress.update {
                                it.copy(
                                    processedCount = p,
                                    completedCount = completed.get(),
                                    skippedCount = skipped.get(),
                                    failedCount = failed.get(),
                                    unavailableCount = unavailable.get()
                                )
                            }
                        }
                    }
                }.awaitAll()
            }
        } catch (_: CancellationException) {
            _progress.update {
                it.copy(
                    isRunning = false,
                    isPaused = false,
                    isCancelled = true,
                    currentTrackTitle = null
                )
            }
            return _progress.value
        }

        _progress.update {
            it.copy(
                isRunning = false,
                isPaused = false,
                isCancelled = cancelRequested.get(),
                currentTrackTitle = null
            )
        }
        return _progress.value
    }

    private suspend fun processSingleSongMetadata(
        song: Song,
        forceReanalyze: Boolean,
        completed: AtomicInteger,
        skipped: AtomicInteger,
        failed: AtomicInteger,
        unavailable: AtomicInteger
    ) {
        val now = Clock.System.now().toEpochMilliseconds()
        val version = AiMetadataRepository.METADATA_ANALYSIS_VERSION

        val previousState = aiMetadataRepository.getAnalysisState(song.id, AnalysisStage.METADATA)
        try {
            val raw = metadataReader.readMetadata(song)

            if (!raw.isAvailable) {
                aiMetadataRepository.updateAvailability(song.id, false)
                aiMetadataRepository.upsertAnalysisState(
                    TrackAnalysisState(
                        songId = song.id,
                        stage = AnalysisStage.METADATA,
                        status = AnalysisStatus.UNAVAILABLE,
                        fileFingerprint = song.fileFingerprint,
                        lastModifiedMs = raw.lastModifiedMs ?: song.lastModifiedMs,
                        analysisVersion = version,
                        retryCount = (previousState?.retryCount ?: 0) + 1,
                        errorMessage = raw.errorMessage ?: "Track file or stream is unavailable",
                        updatedAt = now
                    )
                )
                unavailable.incrementAndGet()
                return
            }

            if (!forceReanalyze &&
                aiMetadataRepository.isTrackUnchanged(
                    songId = song.id,
                    stage = AnalysisStage.METADATA,
                    currentFingerprint = raw.fileFingerprint,
                    currentLastModifiedMs = raw.lastModifiedMs,
                    analysisVersion = version
                )
            ) {
                if (!song.isAvailable) {
                    aiMetadataRepository.updateAvailability(song.id, true)
                }
                skipped.incrementAndGet()
                return
            }

            val normalized = MetadataNormalizer.normalize(song, raw)
            aiMetadataRepository.saveNormalizedMetadata(normalized)
            aiMetadataRepository.upsertAnalysisState(
                TrackAnalysisState(
                    songId = song.id,
                    stage = AnalysisStage.METADATA,
                    status = AnalysisStatus.COMPLETED,
                    fileFingerprint = normalized.fileFingerprint,
                    lastModifiedMs = normalized.lastModifiedMs,
                    analysisVersion = version,
                    retryCount = 0,
                    errorMessage = null,
                    updatedAt = now
                )
            )
            completed.incrementAndGet()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            aiMetadataRepository.upsertAnalysisState(
                TrackAnalysisState(
                    songId = song.id,
                    stage = AnalysisStage.METADATA,
                    status = AnalysisStatus.FAILED,
                    fileFingerprint = song.fileFingerprint,
                    lastModifiedMs = song.lastModifiedMs,
                    analysisVersion = version,
                    retryCount = (previousState?.retryCount ?: 0) + 1,
                    errorMessage = t.message ?: t::class.simpleName ?: "Metadata analysis failed",
                    updatedAt = now
                )
            )
            _progress.update { it.copy(lastError = t.message) }
            failed.incrementAndGet()
        }
    }

    override suspend fun detectDuplicates(): List<DuplicateGroup> {
        val songs = musicRepository.observeAllSongs().first()
        return DuplicateDetector.findDuplicates(songs)
    }

    override fun pause() {
        pausedFlow.value = true
        _progress.update { it.copy(isPaused = true) }
    }

    override fun resume() {
        pausedFlow.value = false
        _progress.update { it.copy(isPaused = false) }
    }

    override fun cancel() {
        cancelRequested.set(true)
        pausedFlow.value = false
    }

    private suspend fun waitIfPausedOrThrowCancelled() {
        if (cancelRequested.get()) throw CancellationException("Metadata analysis cancelled")
        if (pausedFlow.value) {
            pausedFlow.first { !it || cancelRequested.get() }
        }
        if (cancelRequested.get()) throw CancellationException("Metadata analysis cancelled")
    }
}
