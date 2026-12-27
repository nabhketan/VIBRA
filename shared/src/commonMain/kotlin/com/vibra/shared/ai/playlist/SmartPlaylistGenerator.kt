package com.vibra.shared.ai.playlist

import com.vibra.shared.ai.models.GeneratedPlaylistResult
import com.vibra.shared.ai.models.SmartPlaylistCriteria

interface SmartPlaylistGenerator {
    suspend fun generateFromPreset(presetType: String, targetDurationMs: Long? = null): GeneratedPlaylistResult
    suspend fun generateFromCriteria(criteria: SmartPlaylistCriteria): GeneratedPlaylistResult
    suspend fun saveGeneratedPlaylist(result: GeneratedPlaylistResult): String
}
