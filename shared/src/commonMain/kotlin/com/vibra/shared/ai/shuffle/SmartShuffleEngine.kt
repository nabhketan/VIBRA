package com.vibra.shared.ai.shuffle

import com.vibra.shared.ai.models.ShuffleMode
import com.vibra.shared.domain.model.Song

interface SmartShuffleEngine {
    suspend fun shuffleQueue(
        songs: List<Song>,
        mode: ShuffleMode,
        anchorSong: Song? = null,
        seed: Long? = null
    ): List<Song>
}
