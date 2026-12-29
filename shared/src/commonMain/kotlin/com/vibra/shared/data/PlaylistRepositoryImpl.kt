package com.vibra.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.vibra.db.VibraDatabase
import com.vibra.shared.domain.interfaces.PlaylistRepository
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import java.util.UUID

class PlaylistRepositoryImpl(
    private val db: VibraDatabase
) : PlaylistRepository {

    private val queries = db.vibraDatabaseQueries

    override fun observeAllPlaylists(): Flow<List<Playlist>> {
        return queries.selectAllPlaylists()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { list ->
                list.map { p ->
                    val trackCount = queries.selectTracksForPlaylist(p.id).executeAsList().size
                    Playlist(
                        id = p.id,
                        name = p.name,
                        description = p.description,
                        artworkUri = p.artworkUri,
                        isSmart = p.isSmart != 0L,
                        smartRuleJson = p.smartRuleJson,
                        createdAt = p.createdAt,
                        updatedAt = p.updatedAt,
                        trackCount = trackCount
                    )
                }
            }
    }

    override fun observePlaylistTracks(playlistId: String): Flow<List<Song>> {
        return kotlinx.coroutines.flow.combine(
            queries.selectTracksForPlaylist(playlistId).asFlow().mapToList(Dispatchers.Default),
            queries.selectFavoriteSongs().asFlow().mapToList(Dispatchers.Default)
        ) { songs, favs ->
            val favIds = favs.map { it.id }.toSet()
            songs.map {
                Song(
                    id = it.id,
                    title = it.title,
                    artistId = it.artistId,
                    artistName = it.artistName,
                    albumId = it.albumId,
                    albumTitle = it.albumTitle,
                    durationMs = it.durationMs,
                    genre = it.genre,
                    year = it.year?.toInt(),
                    filePath = it.filePath,
                    normalizedPath = it.normalizedPath,
                    artworkUri = it.artworkUri,
                    sourceType = runCatching { SourceType.valueOf(it.sourceType) }.getOrDefault(SourceType.LOCAL),
                    streamUrl = it.streamUrl,
                    mimeType = it.mimeType,
                    dateAdded = it.dateAdded,
                    playCount = it.playCount,
                    lastPlayedAt = it.lastPlayedAt,
                    isFavorite = it.id in favIds,
                    trackNumber = it.trackNumber?.toInt(),
                    albumArtist = it.albumArtist,
                    discNumber = it.discNumber?.toInt(),
                    composer = it.composer
                )
            }
        }
    }

    override suspend fun createPlaylist(
        name: String,
        description: String,
        artworkUri: String?,
        isSmart: Boolean,
        smartRuleJson: String?
    ): Playlist = withContext(Dispatchers.Default) {
        val now = Clock.System.now().toEpochMilliseconds()
        val id = UUID.randomUUID().toString()
        queries.upsertPlaylist(
            id = id,
            name = name,
            description = description,
            artworkUri = artworkUri,
            isSmart = if (isSmart) 1L else 0L,
            smartRuleJson = smartRuleJson,
            createdAt = now,
            updatedAt = now
        )
        Playlist(
            id = id,
            name = name,
            description = description,
            artworkUri = artworkUri,
            isSmart = isSmart,
            smartRuleJson = smartRuleJson,
            createdAt = now,
            updatedAt = now,
            trackCount = 0
        )
    }

    override suspend fun renamePlaylist(playlistId: String, newName: String) = withContext(Dispatchers.Default) {
        val existing = queries.selectPlaylistById(playlistId).executeAsOneOrNull() ?: return@withContext
        val now = Clock.System.now().toEpochMilliseconds()
        queries.upsertPlaylist(
            id = existing.id,
            name = newName,
            description = existing.description,
            artworkUri = existing.artworkUri,
            isSmart = existing.isSmart,
            smartRuleJson = existing.smartRuleJson,
            createdAt = existing.createdAt,
            updatedAt = now
        )
    }

    override suspend fun updatePlaylistDetails(
        playlistId: String,
        name: String,
        description: String,
        artworkUri: String?
    ) = withContext(Dispatchers.Default) {
        val existing = queries.selectPlaylistById(playlistId).executeAsOneOrNull() ?: return@withContext
        val now = Clock.System.now().toEpochMilliseconds()
        queries.upsertPlaylist(
            id = existing.id,
            name = name,
            description = description,
            artworkUri = artworkUri,
            isSmart = existing.isSmart,
            smartRuleJson = existing.smartRuleJson,
            createdAt = existing.createdAt,
            updatedAt = now
        )
    }

    override suspend fun deletePlaylist(playlistId: String) = withContext(Dispatchers.Default) {
        queries.deletePlaylistById(playlistId)
    }

    override suspend fun addTrackToPlaylist(playlistId: String, songId: String) = withContext(Dispatchers.Default) {
        val existingTracks = queries.selectTracksForPlaylist(playlistId).executeAsList()
        if (existingTracks.any { it.id == songId }) return@withContext
        val now = Clock.System.now().toEpochMilliseconds()
        queries.insertPlaylistTrack(
            id = UUID.randomUUID().toString(),
            playlistId = playlistId,
            songId = songId,
            position = existingTracks.size.toLong(),
            addedAt = now
        )
    }

    override suspend fun removeTrackFromPlaylist(playlistId: String, songId: String) = withContext(Dispatchers.Default) {
        queries.deletePlaylistTrack(playlistId, songId)
    }

    override suspend fun reorderPlaylistTracks(playlistId: String, orderedSongIds: List<String>) = withContext(Dispatchers.Default) {
        val now = Clock.System.now().toEpochMilliseconds()
        db.transaction {
            queries.clearPlaylistTracks(playlistId)
            orderedSongIds.forEachIndexed { index, songId ->
                queries.insertPlaylistTrack(
                    id = UUID.randomUUID().toString(),
                    playlistId = playlistId,
                    songId = songId,
                    position = index.toLong(),
                    addedAt = now
                )
            }
        }
    }
}
