package com.vibra.shared.domain.interfaces

import com.vibra.shared.domain.model.SavedStream
import com.vibra.shared.domain.model.Song

data class OnlineTrackResult(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "Online",
    val durationMs: Long = 0L,
    val artworkUrl: String? = null,
    val streamUrl: String?,
    val providerName: String,
    val isPlayable: Boolean,
    val limitationNote: String? = null
)

interface OnlineMusicProvider {
    val providerName: String
    val supportsSearch: Boolean

    suspend fun search(query: String, limit: Int = 25): List<OnlineTrackResult>
    suspend fun validateAndResolveUrl(url: String): Result<SavedStream>
    fun toSong(stream: SavedStream): Song
}
