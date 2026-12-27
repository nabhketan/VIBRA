package com.vibra.shared.ai.analysis

import com.vibra.shared.ai.models.AnalysisProgress
import com.vibra.shared.ai.models.AnalysisStage
import com.vibra.shared.ai.models.AudioFeatures
import com.vibra.shared.ai.models.DuplicateGroup
import com.vibra.shared.ai.models.NormalizedTrackMetadata
import com.vibra.shared.ai.models.RawTrackMetadata
import com.vibra.shared.ai.models.StageStatusSummary
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface MusicAnalysisEngine {
    val progress: StateFlow<AnalysisProgress>

    fun observeStageSummary(stage: AnalysisStage): Flow<StageStatusSummary>

    suspend fun analyzeLibrary(
        stage: AnalysisStage = AnalysisStage.METADATA,
        forceReanalyze: Boolean = false
    ): AnalysisProgress

    suspend fun analyzeSongs(
        songs: List<Song>,
        stage: AnalysisStage = AnalysisStage.METADATA,
        forceReanalyze: Boolean = false
    ): AnalysisProgress

    suspend fun detectDuplicates(): List<DuplicateGroup>

    fun pause()
    fun resume()
    fun cancel()
}

interface AudioFeatureExtractor {
    val extractorVersion: String
    suspend fun extractFeatures(song: Song): Result<AudioFeatures>
}

interface PlatformMetadataReader {
    suspend fun readMetadata(song: Song): RawTrackMetadata
}
