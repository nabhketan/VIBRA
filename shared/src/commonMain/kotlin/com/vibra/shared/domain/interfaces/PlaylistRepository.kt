package com.vibra.shared.domain.interfaces

import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.Flow

interface PlaylistRepository {
    fun observeAllPlaylists(): Flow<List<Playlist>>
    fun observePlaylistTracks(playlistId: String): Flow<List<Song>>

    suspend fun createPlaylist(
        name: String,
        description: String = "",
        artworkUri: String? = null,
        isSmart: Boolean = false,
        smartRuleJson: String? = null
    ): Playlist

    suspend fun renamePlaylist(playlistId: String, newName: String)
    suspend fun updatePlaylistDetails(playlistId: String, name: String, description: String, artworkUri: String?)
    suspend fun deletePlaylist(playlistId: String)

    suspend fun addTrackToPlaylist(playlistId: String, songId: String)
    suspend fun removeTrackFromPlaylist(playlistId: String, songId: String)
    suspend fun reorderPlaylistTracks(playlistId: String, orderedSongIds: List<String>)
}
