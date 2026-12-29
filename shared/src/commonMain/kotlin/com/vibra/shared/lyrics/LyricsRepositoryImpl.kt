package com.vibra.shared.lyrics

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToOneOrNull
import com.vibra.db.VibraDatabase
import com.vibra.shared.domain.interfaces.LyricsRepository
import com.vibra.shared.domain.model.LyricsData
import com.vibra.shared.domain.model.LyricsFormat
import com.vibra.shared.domain.model.Song
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
private data class LrcLibResponse(
    val syncedLyrics: String? = null,
    val plainLyrics: String? = null
)

class LyricsRepositoryImpl(
    private val db: VibraDatabase,
    private val httpClient: HttpClient
) : LyricsRepository {

    private val queries = db.vibraDatabaseQueries

    private fun com.vibra.db.Lyrics.toDomain(): LyricsData {
        val parsedFormat = runCatching { LyricsFormat.valueOf(format) }.getOrDefault(LyricsFormat.PLAIN)
        val (detectedFormat, lines) = LrcParser.parse(content, parsedFormat)
        return LyricsData(
            id = id,
            songId = songId,
            format = detectedFormat,
            content = content,
            lines = lines,
            source = source,
            updatedAt = updatedAt,
            filePath = filePath,
            syncStatus = syncStatus
        )
    }

    override fun observeLyricsForSong(songId: String): Flow<LyricsData?> {
        return queries.selectLyricsBySongId(songId)
            .asFlow()
            .mapToOneOrNull(Dispatchers.Default)
            .map { it?.toDomain() }
    }

    override suspend fun getLyricsForSong(songId: String): LyricsData? = withContext(Dispatchers.Default) {
        queries.selectLyricsBySongId(songId).executeAsOneOrNull()?.toDomain()
    }

    override suspend fun saveLyrics(
        songId: String,
        format: LyricsFormat,
        content: String,
        source: String
    ) = withContext(Dispatchers.Default) {
        val (detectedFormat, parsedLines) = LrcParser.parse(content, format)
        val now = Clock.System.now().toEpochMilliseconds()
        val existing = queries.selectLyricsBySongId(songId).executeAsOneOrNull()
        val syncStatus = if (detectedFormat == LyricsFormat.LRC && parsedLines.any { it.timestampMs != null }) {
            "SYNCED"
        } else {
            "UNSYNCED"
        }
        queries.upsertLyrics(
            id = existing?.id ?: UUID.randomUUID().toString(),
            songId = songId,
            format = detectedFormat.name,
            content = content,
            source = source,
            updatedAt = now,
            filePath = existing?.filePath,
            syncStatus = syncStatus
        )
    }

    override suspend fun saveSyncedLrc(
        songId: String,
        lrcContent: String,
        filePath: String?,
        source: String
    ): Result<LyricsData> = withContext(Dispatchers.Default) {
        runCatching {
            val (detectedFormat, parsedLines) = LrcParser.parse(lrcContent, LyricsFormat.LRC)
            require(detectedFormat == LyricsFormat.LRC && parsedLines.isNotEmpty() && parsedLines.all { it.timestampMs != null }) {
                "LRC content must contain valid [mm:ss.xx] timestamps for every lyric line."
            }
            val now = Clock.System.now().toEpochMilliseconds()
            val existing = queries.selectLyricsBySongId(songId).executeAsOneOrNull()
            val id = existing?.id ?: UUID.randomUUID().toString()
            queries.upsertLyrics(
                id = id,
                songId = songId,
                format = LyricsFormat.LRC.name,
                content = lrcContent,
                source = source,
                updatedAt = now,
                filePath = filePath ?: existing?.filePath,
                syncStatus = "SYNCED"
            )
            LyricsData(
                id = id,
                songId = songId,
                format = LyricsFormat.LRC,
                content = lrcContent,
                lines = parsedLines,
                source = source,
                updatedAt = now,
                filePath = filePath ?: existing?.filePath,
                syncStatus = "SYNCED"
            )
        }
    }

    override suspend fun importLrcContent(songId: String, lrcContent: String) {
        saveLyrics(songId, LyricsFormat.LRC, lrcContent, source = "IMPORTED_LRC")
    }

    override suspend fun fetchOnlineLyrics(song: Song): LyricsData? = withContext(Dispatchers.IO) {
        val response = runCatching {
            httpClient.get("https://lrclib.net/api/get") {
                parameter("track_name", song.title)
                parameter("artist_name", song.artistName)
                if (song.albumTitle.isNotBlank() && song.albumTitle != "Unknown Album") {
                    parameter("album_name", song.albumTitle)
                }
                if (song.durationMs > 0L) {
                    parameter("duration", song.durationMs / 1000L)
                }
            }.body<LrcLibResponse>()
        }.getOrNull() ?: return@withContext null

        val synced = response.syncedLyrics?.takeIf { it.isNotBlank() }
        val plain = response.plainLyrics?.takeIf { it.isNotBlank() }
        when {
            synced != null -> {
                saveLyrics(song.id, LyricsFormat.LRC, synced, source = "LRCLIB")
                getLyricsForSong(song.id)
            }
            plain != null -> {
                saveLyrics(song.id, LyricsFormat.PLAIN, plain, source = "LRCLIB")
                getLyricsForSong(song.id)
            }
            else -> null
        }
    }

    override suspend fun deleteLyrics(songId: String) = withContext(Dispatchers.Default) {
        queries.deleteLyricsBySongId(songId)
    }
}
