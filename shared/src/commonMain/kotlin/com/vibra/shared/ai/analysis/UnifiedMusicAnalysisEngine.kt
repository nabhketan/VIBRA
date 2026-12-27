package com.vibra.shared.ai.analysis

import com.vibra.shared.ai.classification.MusicClassifier
import com.vibra.shared.ai.models.AnalysisProgress
import com.vibra.shared.ai.models.AnalysisStage
import com.vibra.shared.ai.models.AnalysisStatus
import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.DuplicateGroup
import com.vibra.shared.ai.models.ModelVersionInfo
import com.vibra.shared.ai.models.StageStatusSummary
import com.vibra.shared.ai.models.TrackAnalysisState
import com.vibra.shared.ai.repository.AiAudioRepository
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
 * Full multi-stage implementation of [MusicAnalysisEngine] covering:
 * - Stage 1: METADATA (normalization, SHA-256 fingerprint, availability, duplicates)
 * - Stage 2: AUDIO_FEATURES (real PCM DSP extraction with caching & incremental skip)
 * - Stage 3: CLASSIFICATION (hybrid mood & genre labeling respecting user overrides)
 */
class UnifiedMusicAnalysisEngine(
    private val musicRepository: MusicRepository,
    private val aiMetadataRepository: AiMetadataRepository,
    private val aiAudioRepository: AiAudioRepository,
    private val metadataReader: PlatformMetadataReader,
    private val audioFeatureExtractor: AudioFeatureExtractor,
    private val musicClassifier: MusicClassifier,
    private val themeRepository: ThemeRepository,
    private val maxConcurrency: Int = 3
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

        cancelRequested.set(false)
        pausedFlow.value = false
        registerModelForStage(stage)

        val total = songs.size
        val processed = AtomicInteger(0)
        val completed = AtomicInteger(0)
        val skipped = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val unavailable = AtomicInteger(0)

        _progress.value = AnalysisProgress(stage = stage, isRunning = true, totalCount = total)

        val semaphore = Semaphore(maxConcurrency.coerceIn(1, 4))

        try {
            coroutineScope {
                songs.map { song ->
                    async(Dispatchers.Default) {
                        waitIfPausedOrThrowCancelled()
                        semaphore.withPermit {
                            waitIfPausedOrThrowCancelled()
                            _progress.update { it.copy(currentTrackTitle = song.title) }
                            when (stage) {
                                AnalysisStage.METADATA -> processMetadata(song, forceReanalyze, completed, skipped, failed, unavailable)
                                AnalysisStage.AUDIO_FEATURES -> processAudioFeatures(song, forceReanalyze, completed, skipped, failed, unavailable)
                                AnalysisStage.CLASSIFICATION -> processClassification(song, forceReanalyze, completed, skipped, failed, unavailable)
                            }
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
                it.copy(isRunning = false, isPaused = false, isCancelled = true, currentTrackTitle = null)
            }
            return _progress.value
        }

        _progress.update {
            it.copy(isRunning = false, isPaused = false, isCancelled = cancelRequested.get(), currentTrackTitle = null)
        }
        return _progress.value
    }

    private suspend fun processMetadata(
        song: Song,
        forceReanalyze: Boolean,
        completed: AtomicInteger,
        skipped: AtomicInteger,
        failed: AtomicInteger,
        unavailable: AtomicInteger
    ) {
        val now = Clock.System.now().toEpochMilliseconds()
        val version = AiMetadataRepository.METADATA_ANALYSIS_VERSION
        val prev = aiMetadataRepository.getAnalysisState(song.id, AnalysisStage.METADATA)
        try {
            val raw = metadataReader.readMetadata(song)
            if (!raw.isAvailable) {
                aiMetadataRepository.updateAvailability(song.id, false)
                aiMetadataRepository.upsertAnalysisState(
                    TrackAnalysisState(song.id, AnalysisStage.METADATA, AnalysisStatus.UNAVAILABLE, song.fileFingerprint, raw.lastModifiedMs ?: song.lastModifiedMs, version, (prev?.retryCount ?: 0) + 1, raw.errorMessage ?: "Unavailable", now)
                )
                unavailable.incrementAndGet()
                return
            }
            if (!forceReanalyze && aiMetadataRepository.isTrackUnchanged(song.id, AnalysisStage.METADATA, raw.fileFingerprint, raw.lastModifiedMs, version)) {
                if (!song.isAvailable) aiMetadataRepository.updateAvailability(song.id, true)
                skipped.incrementAndGet()
                return
            }
            val normalized = MetadataNormalizer.normalize(song, raw)
            aiMetadataRepository.saveNormalizedMetadata(normalized)
            aiMetadataRepository.upsertAnalysisState(
                TrackAnalysisState(song.id, AnalysisStage.METADATA, AnalysisStatus.COMPLETED, normalized.fileFingerprint, normalized.lastModifiedMs, version, 0, null, now)
            )
            completed.incrementAndGet()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            aiMetadataRepository.upsertAnalysisState(
                TrackAnalysisState(song.id, AnalysisStage.METADATA, AnalysisStatus.FAILED, song.fileFingerprint, song.lastModifiedMs, version, (prev?.retryCount ?: 0) + 1, t.message, now)
            )
            _progress.update { it.copy(lastError = t.message) }
            failed.incrementAndGet()
        }
    }

    private suspend fun processAudioFeatures(
        song: Song,
        forceReanalyze: Boolean,
        completed: AtomicInteger,
        skipped: AtomicInteger,
        failed: AtomicInteger,
        unavailable: AtomicInteger
    ) {
        val now = Clock.System.now().toEpochMilliseconds()
        val version = audioFeatureExtractor.extractorVersion
        val prev = aiMetadataRepository.getAnalysisState(song.id, AnalysisStage.AUDIO_FEATURES)

        if (!song.isAvailable || song.sourceType != SourceType.LOCAL) {
            aiMetadataRepository.upsertAnalysisState(
                TrackAnalysisState(
                    song.id,
                    AnalysisStage.AUDIO_FEATURES,
                    if (song.sourceType != SourceType.LOCAL) AnalysisStatus.SKIPPED else AnalysisStatus.UNAVAILABLE,
                    song.fileFingerprint,
                    song.lastModifiedMs,
                    version,
                    prev?.retryCount ?: 0,
                    if (song.sourceType != SourceType.LOCAL) "Offline DSP extraction only runs on local files" else "Track unavailable",
                    now
                )
            )
            if (song.sourceType != SourceType.LOCAL) skipped.incrementAndGet() else unavailable.incrementAndGet()
            return
        }

        if (!forceReanalyze && aiMetadataRepository.isTrackUnchanged(
                song.id,
                AnalysisStage.AUDIO_FEATURES,
                song.fileFingerprint,
                song.lastModifiedMs,
                version
            ) && aiAudioRepository.getAudioFeatures(song.id)?.status == AnalysisStatus.COMPLETED
        ) {
            skipped.incrementAndGet()
            return
        }

        val result = audioFeatureExtractor.extractFeatures(song)
        result.onSuccess { features ->
            aiAudioRepository.saveAudioFeatures(features)
            aiMetadataRepository.upsertAnalysisState(
                TrackAnalysisState(song.id, AnalysisStage.AUDIO_FEATURES, AnalysisStatus.COMPLETED, song.fileFingerprint, song.lastModifiedMs, version, 0, null, now)
            )
            completed.incrementAndGet()
        }.onFailure { err ->
            if (err is CancellationException) throw err
            aiAudioRepository.saveAudioFeatures(
                AudioFeatures(
                    songId = song.id,
                    analysisVersion = version,
                    status = AnalysisStatus.FAILED,
                    errorMessage = err.message ?: err::class.simpleName,
                    updatedAt = now
                )
            )
            aiMetadataRepository.upsertAnalysisState(
                TrackAnalysisState(song.id, AnalysisStage.AUDIO_FEATURES, AnalysisStatus.FAILED, song.fileFingerprint, song.lastModifiedMs, version, (prev?.retryCount ?: 0) + 1, err.message, now)
            )
            _progress.update { it.copy(lastError = "${song.title}: ${err.message}") }
            failed.incrementAndGet()
        }
    }

    private suspend fun processClassification(
        song: Song,
        forceReanalyze: Boolean,
        completed: AtomicInteger,
        skipped: AtomicInteger,
        failed: AtomicInteger,
        unavailable: AtomicInteger
    ) {
        val now = Clock.System.now().toEpochMilliseconds()
        val version = musicClassifier.modelVersion
        val prev = aiMetadataRepository.getAnalysisState(song.id, AnalysisStage.CLASSIFICATION)

        if (!song.isAvailable) {
            unavailable.incrementAndGet()
            return
        }

        if (!forceReanalyze && aiMetadataRepository.isTrackUnchanged(
                song.id,
                AnalysisStage.CLASSIFICATION,
                song.fileFingerprint,
                song.lastModifiedMs,
                version
            )
        ) {
            skipped.incrementAndGet()
            return
        }

        try {
            val features = aiAudioRepository.getAudioFeatures(song.id)
                ?.takeIf { it.status == AnalysisStatus.COMPLETED }
            musicClassifier.classifyTrack(song, features)
            aiMetadataRepository.upsertAnalysisState(
                TrackAnalysisState(song.id, AnalysisStage.CLASSIFICATION, AnalysisStatus.COMPLETED, song.fileFingerprint, song.lastModifiedMs, version, 0, null, now)
            )
            completed.incrementAndGet()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            aiMetadataRepository.upsertAnalysisState(
                TrackAnalysisState(song.id, AnalysisStage.CLASSIFICATION, AnalysisStatus.FAILED, song.fileFingerprint, song.lastModifiedMs, version, (prev?.retryCount ?: 0) + 1, t.message, now)
            )
            _progress.update { it.copy(lastError = "${song.title}: ${t.message}") }
            failed.incrementAndGet()
        }
    }

    private suspend fun registerModelForStage(stage: AnalysisStage) {
        val now = Clock.System.now().toEpochMilliseconds()
        when (stage) {
            AnalysisStage.METADATA -> aiMetadataRepository.registerDefaultMetadataAnalyzer()
            AnalysisStage.AUDIO_FEATURES -> aiMetadataRepository.registerModelVersion(
                ModelVersionInfo(
                    id = "vibra-dsp-v1",
                    component = "AudioFeatureExtractorImpl (Pure KMP FFT/Autocorrelation/Chroma)",
                    version = audioFeatureExtractor.extractorVersion,
                    source = "First-party VIBRA DSP engine",
                    license = "Project internal (no third-party ML weights)",
                    inputFormat = "Mono PCM float segment (up to 45s @ 22,050 Hz)",
                    supportedPlatforms = "Android (MediaCodec), Windows (JDK WAV + Headless VLC)",
                    isEnabled = true,
                    registeredAt = now
                )
            )
            AnalysisStage.CLASSIFICATION -> aiMetadataRepository.registerModelVersion(
                ModelVersionInfo(
                    id = "vibra-classifier-hybrid-v1",
                    component = "HybridMoodClassifier + HybridGenreClassifier",
                    version = musicClassifier.modelVersion,
                    source = "First-party VIBRA hybrid rules over measured DSP + metadata",
                    license = "Project internal (no third-party ML weights)",
                    inputFormat = "AudioFeatures + normalized Song metadata",
                    supportedPlatforms = "Android, Windows (JVM)",
                    isEnabled = true,
                    registeredAt = now
                )
            )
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
        if (cancelRequested.get()) throw CancellationException("Analysis cancelled")
        if (pausedFlow.value) {
            pausedFlow.first { !it || cancelRequested.get() }
        }
        if (cancelRequested.get()) throw CancellationException("Analysis cancelled")
    }
}
