package com.vibra.shared.data

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.vibra.db.VibraDatabase
import com.vibra.shared.ai.analysis.MetadataNormalizer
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
            isFavorite = id in favoriteIds,
            trackNumber = trackNumber?.toInt(),
            fileSizeBytes = fileSizeBytes,
            bitrateKbps = bitrateKbps?.toInt(),
            audioFormat = audioFormat,
            fileFingerprint = fileFingerprint,
            lastModifiedMs = lastModifiedMs,
            isAvailable = isAvailable != 0L,
            normalizedTitle = normalizedTitle,
            normalizedArtist = normalizedArtist,
            normalizedAlbum = normalizedAlbum,
            metadataQuality = metadataQuality.toFloat(),
            albumArtist = albumArtist,
            discNumber = discNumber?.toInt(),
            composer = composer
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
                val normalizedPath = MetadataNormalizer.normalizePath(song.normalizedPath)
                val existing = queries.selectSongByNormalizedPath(normalizedPath).executeAsOneOrNull()
                    ?: queries.selectSongByNormalizedPath(song.normalizedPath).executeAsOneOrNull()
                val targetId = existing?.id ?: song.id
                val normTitle = song.normalizedTitle ?: MetadataNormalizer.normalizeKey(song.title)
                val normArtist = song.normalizedArtist ?: MetadataNormalizer.normalizeKey(song.artistName)
                val normAlbum = song.normalizedAlbum ?: MetadataNormalizer.normalizeKey(song.albumTitle)
                val artistId = song.artistId ?: existing?.artistId ?: MetadataNormalizer.stableEntityId("artist", normArtist)
                val albumId = song.albumId ?: existing?.albumId ?: MetadataNormalizer.stableEntityId("album", "${normAlbum}_$artistId")

                queries.upsertArtist(artistId, song.artistName, song.artworkUri ?: existing?.artworkUri)
                queries.upsertAlbum(albumId, song.albumTitle, artistId, song.year?.toLong() ?: existing?.year, song.artworkUri ?: existing?.artworkUri)

                queries.upsertSong(
                    id = targetId,
                    title = song.title,
                    artistId = artistId,
                    artistName = song.artistName,
                    albumId = albumId,
                    albumTitle = song.albumTitle,
                    durationMs = if (song.durationMs > 0L) song.durationMs else (existing?.durationMs ?: 0L),
                    genre = song.genre ?: existing?.genre,
                    year = song.year?.toLong() ?: existing?.year,
                    filePath = song.filePath,
                    normalizedPath = existing?.normalizedPath ?: normalizedPath,
                    artworkUri = song.artworkUri ?: existing?.artworkUri,
                    sourceType = song.sourceType.name,
                    streamUrl = song.streamUrl ?: existing?.streamUrl,
                    mimeType = song.mimeType ?: existing?.mimeType,
                    dateAdded = existing?.dateAdded ?: song.dateAdded,
                    playCount = existing?.playCount ?: song.playCount,
                    lastPlayedAt = existing?.lastPlayedAt ?: song.lastPlayedAt,
                    trackNumber = song.trackNumber?.toLong() ?: existing?.trackNumber,
                    fileSizeBytes = song.fileSizeBytes ?: existing?.fileSizeBytes,
                    bitrateKbps = song.bitrateKbps?.toLong() ?: existing?.bitrateKbps,
                    audioFormat = song.audioFormat ?: existing?.audioFormat,
                    fileFingerprint = song.fileFingerprint ?: existing?.fileFingerprint,
                    lastModifiedMs = song.lastModifiedMs ?: existing?.lastModifiedMs,
                    isAvailable = if (song.isAvailable) 1L else 0L,
                    normalizedTitle = existing?.normalizedTitle ?: normTitle,
                    normalizedArtist = existing?.normalizedArtist ?: normArtist,
                    normalizedAlbum = existing?.normalizedAlbum ?: normAlbum,
                    metadataQuality = if (song.metadataQuality > 0f) song.metadataQuality.toDouble() else (existing?.metadataQuality ?: 0.0),
                    albumArtist = song.albumArtist ?: existing?.albumArtist,
                    discNumber = song.discNumber?.toLong() ?: existing?.discNumber,
                    composer = song.composer ?: existing?.composer
                )
            }
        }
    }

    override suspend fun updateSongMetadata(
        songId: String,
        title: String,
        artistName: String,
        albumTitle: String,
        albumArtist: String?,
        genre: String?,
        year: Int?,
        trackNumber: Int?,
        discNumber: Int?,
        composer: String?,
        artworkUri: String?
    ): Result<Song> = withContext(Dispatchers.Default) {
        runCatching {
            val cleanTitle = title.trim()
            require(cleanTitle.isNotEmpty()) { "Song title cannot be empty." }
            val existing = queries.selectSongById(songId).executeAsOneOrNull()
                ?: error("Song not found in library.")
            val cleanArtist = artistName.trim().ifEmpty { "Unknown Artist" }
            val cleanAlbum = albumTitle.trim().ifEmpty { "Unknown Album" }
            val cleanAlbumArtist = albumArtist?.trim()?.takeIf { it.isNotEmpty() }
            val cleanGenre = genre?.trim()?.takeIf { it.isNotEmpty() }
            val cleanComposer = composer?.trim()?.takeIf { it.isNotEmpty() }
            val cleanArtwork = artworkUri?.trim()?.takeIf { it.isNotEmpty() }
            val normTitle = MetadataNormalizer.normalizeKey(cleanTitle)
            val normArtist = MetadataNormalizer.normalizeKey(cleanArtist)
            val normAlbum = MetadataNormalizer.normalizeKey(cleanAlbum)
            val artistId = MetadataNormalizer.stableEntityId("artist", normArtist)
            val albumId = MetadataNormalizer.stableEntityId("album", "${normAlbum}_$artistId")

            db.transaction {
                queries.upsertArtist(artistId, cleanArtist, cleanArtwork)
                queries.upsertAlbum(albumId, cleanAlbum, artistId, year?.toLong(), cleanArtwork)
                queries.updateSongMetadata(
                    title = cleanTitle,
                    artistId = artistId,
                    artistName = cleanArtist,
                    albumId = albumId,
                    albumTitle = cleanAlbum,
                    albumArtist = cleanAlbumArtist,
                    genre = cleanGenre,
                    year = year?.toLong(),
                    trackNumber = trackNumber?.toLong(),
                    discNumber = discNumber?.toLong(),
                    composer = cleanComposer,
                    artworkUri = cleanArtwork,
                    normalizedTitle = normTitle,
                    normalizedArtist = normArtist,
                    normalizedAlbum = normAlbum,
                    id = songId
                )
            }
            val updated = queries.selectSongById(songId).executeAsOne()
            val fav = queries.isFavorite(songId).executeAsOne()
            updated.toDomain(if (fav) setOf(songId) else emptySet())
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
