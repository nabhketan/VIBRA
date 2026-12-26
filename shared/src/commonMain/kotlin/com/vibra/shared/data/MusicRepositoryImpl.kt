package com.vibra.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.vibra.db.VibraDatabase
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.model.Album
import com.vibra.shared.domain.model.Artist
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import java.util.UUID

class MusicRepositoryImpl(
    private val db: VibraDatabase
) : MusicRepository {

    private val queries = db.vibraDatabaseQueries

    private fun observeFavoriteIds(): Flow<Set<String>> {
        return queries.selectFavoriteSongs()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { list -> list.map { it.id }.toSet() }
    }

    private fun com.vibra.db.Song.toDomain(favoriteIds: Set<String> = emptySet()): Song {
        return Song(
            id = id,
            title = title,
            artistId = artistId,
            artistName = artistName,
            albumId = albumId,
            albumTitle = albumTitle,
            durationMs = durationMs,
            genre = genre,
            year = year?.toInt(),
            filePath = filePath,
            normalizedPath = normalizedPath,
            artworkUri = artworkUri,
            sourceType = runCatching { SourceType.valueOf(sourceType) }.getOrDefault(SourceType.LOCAL),
            streamUrl = streamUrl,
            mimeType = mimeType,
            dateAdded = dateAdded,
            playCount = playCount,
            lastPlayedAt = lastPlayedAt,
            isFavorite = id in favoriteIds
        )
    }

    override fun observeAllSongs(): Flow<List<Song>> {
        return combine(
            queries.selectAllSongs().asFlow().mapToList(Dispatchers.Default),
            observeFavoriteIds()
        ) { songs, favIds -> songs.map { it.toDomain(favIds) } }
    }

    override fun observeRecentlyAdded(limit: Int): Flow<List<Song>> {
        return combine(
            queries.selectRecentlyAddedSongs(limit.toLong()).asFlow().mapToList(Dispatchers.Default),
            observeFavoriteIds()
        ) { songs, favIds -> songs.map { it.toDomain(favIds) } }
    }

    override fun observeRecentlyPlayed(limit: Int): Flow<List<Song>> {
        return combine(
            queries.selectRecentlyPlayedSongs(limit.toLong()).asFlow().mapToList(Dispatchers.Default),
            observeFavoriteIds()
        ) { songs, favIds -> songs.map { it.toDomain(favIds) } }
    }

    override fun observeMostPlayed(limit: Int): Flow<List<Song>> {
        return combine(
            queries.selectMostPlayedSongs(limit.toLong()).asFlow().mapToList(Dispatchers.Default),
            observeFavoriteIds()
        ) { songs, favIds -> songs.map { it.toDomain(favIds) } }
    }

    override fun observeFavorites(): Flow<List<Song>> {
        return queries.selectFavoriteSongs()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { songs -> songs.map { it.toDomain(setOf(it.id)) } }
    }

    override fun observeAlbums(): Flow<List<Album>> {
        return queries.selectAllAlbums()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { albums ->
                albums.map {
                    Album(
                        id = it.id,
                        title = it.title,
                        artistId = it.artistId,
                        year = it.year?.toInt(),
                        artworkUri = it.artworkUri
                    )
                }
            }
    }

    override fun observeArtists(): Flow<List<Artist>> {
        return queries.selectAllArtists()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { artists ->
                artists.map {
                    Artist(
                        id = it.id,
                        name = it.name,
                        artworkUri = it.artworkUri
                    )
                }
            }
    }

    override fun searchSongs(query: String): Flow<List<Song>> {
        return combine(
            queries.searchSongs(query).asFlow().mapToList(Dispatchers.Default),
            observeFavoriteIds()
        ) { songs, favIds -> songs.map { it.toDomain(favIds) } }
    }

    override suspend fun getSongById(id: String): Song? = withContext(Dispatchers.Default) {
        val dbSong = queries.selectSongById(id).executeAsOneOrNull() ?: return@withContext null
        val fav = queries.isFavorite(id).executeAsOne()
        dbSong.toDomain(if (fav) setOf(id) else emptySet())
    }

    override suspend fun upsertSongs(songs: List<Song>) = withContext(Dispatchers.Default) {
        db.transaction {
            for (song in songs) {
                val existing = queries.selectSongByNormalizedPath(song.normalizedPath).executeAsOneOrNull()
                val targetId = existing?.id ?: song.id
                val artistId = song.artistId ?: "artist_${song.artistName.lowercase().hashCode()}"
                val albumId = song.albumId ?: "album_${song.albumTitle.lowercase().hashCode()}_${artistId}"

                queries.upsertArtist(artistId, song.artistName, song.artworkUri)
                queries.upsertAlbum(albumId, song.albumTitle, artistId, song.year?.toLong(), song.artworkUri)

                queries.upsertSong(
                    id = targetId,
                    title = song.title,
                    artistId = artistId,
                    artistName = song.artistName,
                    albumId = albumId,
                    albumTitle = song.albumTitle,
                    durationMs = song.durationMs,
                    genre = song.genre,
                    year = song.year?.toLong(),
                    filePath = song.filePath,
                    normalizedPath = song.normalizedPath,
                    artworkUri = song.artworkUri,
                    sourceType = song.sourceType.name,
                    streamUrl = song.streamUrl,
                    mimeType = song.mimeType,
                    dateAdded = existing?.dateAdded ?: song.dateAdded,
                    playCount = existing?.playCount ?: song.playCount,
                    lastPlayedAt = existing?.lastPlayedAt ?: song.lastPlayedAt
                )
            }
        }
    }

    override suspend fun deleteSong(id: String) = withContext(Dispatchers.Default) {
        queries.deleteSongById(id)
    }

    override suspend fun toggleFavorite(songId: String): Boolean = withContext(Dispatchers.Default) {
        val currentlyFav = queries.isFavorite(songId).executeAsOne()
        if (currentlyFav) {
            queries.deleteFavorite(songId)
            false
        } else {
            queries.insertFavorite(songId, Clock.System.now().toEpochMilliseconds())
            true
        }
    }

    override suspend fun recordPlayback(songId: String, durationPlayedMs: Long) = withContext(Dispatchers.Default) {
        val now = Clock.System.now().toEpochMilliseconds()
        db.transaction {
            queries.incrementPlayCount(now, songId)
            queries.insertPlaybackHistory(
                id = UUID.randomUUID().toString(),
                songId = songId,
                playedAt = now,
                durationPlayedMs = durationPlayedMs
            )
        }
    }
}
