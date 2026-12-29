package com.vibra.shared.domain.interfaces

import com.vibra.shared.domain.model.Album
import com.vibra.shared.domain.model.Artist
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.Flow

interface MusicRepository {
    fun observeAllSongs(): Flow<List<Song>>
    fun observeRecentlyAdded(limit: Int = 30): Flow<List<Song>>
    fun observeRecentlyPlayed(limit: Int = 30): Flow<List<Song>>
    fun observeMostPlayed(limit: Int = 30): Flow<List<Song>>
    fun observeFavorites(): Flow<List<Song>>
    fun observeAlbums(): Flow<List<Album>>
    fun observeArtists(): Flow<List<Artist>>
    fun searchSongs(query: String): Flow<List<Song>>

    suspend fun getSongById(id: String): Song?
    suspend fun upsertSongs(songs: List<Song>)
    suspend fun updateSongMetadata(
        songId: String,
        title: String,
        artistName: String,
        albumTitle: String,
        albumArtist: String? = null,
        genre: String? = null,
        year: Int? = null,
        trackNumber: Int? = null,
        discNumber: Int? = null,
        composer: String? = null,
        artworkUri: String? = null
    ): Result<Song>
    suspend fun deleteSong(id: String)
    suspend fun toggleFavorite(songId: String): Boolean
    suspend fun recordPlayback(songId: String, durationPlayedMs: Long)
}
