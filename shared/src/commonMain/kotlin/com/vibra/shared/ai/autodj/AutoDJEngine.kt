package com.vibra.shared.ai.autodj

import com.vibra.shared.ai.models.AutoDJDecision
import com.vibra.shared.ai.models.AutoDJState
import com.vibra.shared.ai.models.RecommendationItem
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.StateFlow

interface AutoDJEngine {
    val state: StateFlow<AutoDJState>
    fun setEnabled(enabled: Boolean)
    suspend fun generateUpcoming(currentSong: Song?, count: Int = 5): List<RecommendationItem>
    suspend fun recordDecision(songId: String, decision: AutoDJDecision)
}
