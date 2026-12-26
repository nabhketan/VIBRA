package com.vibra.shared.online

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.vibra.db.VibraDatabase
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.model.SavedStream
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import com.vibra.shared.domain.model.StreamValidationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class OnlineMusicRepository(
    private val db: VibraDatabase,
    private val musicRepository: MusicRepository
) {
    private val queries = db.vibraDatabaseQueries

    fun observeSavedStreams(): Flow<List<SavedStream>> {
        return queries.selectAllSavedStreams()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { list ->
                list.map {
                    SavedStream(
                        id = it.id,
                        sourceUrl = it.sourceUrl,
                        title = it.title,
                        artist = it.artist,
                        artworkUrl = it.artworkUrl,
                        durationMs = it.durationMs,
                        providerName = it.providerName,
                        lastValidationStatus = runCatching {
                            StreamValidationStatus.valueOf(it.lastValidationStatus)
                        }.getOrDefault(StreamValidationStatus.VALID),
                        lastValidatedAt = it.lastValidatedAt,
                        mimeType = it.mimeType
                    )
                }
            }
    }

    suspend fun saveStream(stream: SavedStream): Song = withContext(Dispatchers.Default) {
        queries.upsertSavedStream(
            id = stream.id,
            sourceUrl = stream.sourceUrl,
            title = stream.title,
            artist = stream.artist,
            artworkUrl = stream.artworkUrl,
            durationMs = stream.durationMs,
            providerName = stream.providerName,
            lastValidationStatus = stream.lastValidationStatus.name,
            lastValidatedAt = stream.lastValidatedAt,
            mimeType = stream.mimeType
        )
        val song = stream.toSong()
        musicRepository.upsertSongs(listOf(song))
        song
    }

    suspend fun deleteStream(streamId: String) = withContext(Dispatchers.Default) {
        queries.deleteSavedStreamById(streamId)
        musicRepository.deleteSong("stream_$streamId")
    }

    fun SavedStream.toSong(): Song {
        return Song(
            id = "stream_$id",
            title = title,
            artistName = artist,
            albumTitle = providerName,
            durationMs = durationMs ?: 0L,
            filePath = sourceUrl,
            normalizedPath = sourceUrl.lowercase(),
            artworkUri = artworkUrl,
            sourceType = if (providerName == "Direct URL") SourceType.ONLINE_URL else SourceType.ONLINE_PROVIDER,
            streamUrl = sourceUrl,
            mimeType = mimeType,
            dateAdded = lastValidatedAt
        )
    }
}
