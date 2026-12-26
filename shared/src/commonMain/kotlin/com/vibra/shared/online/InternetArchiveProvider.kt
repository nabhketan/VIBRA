package com.vibra.shared.online

import com.vibra.shared.domain.interfaces.OnlineMusicProvider
import com.vibra.shared.domain.interfaces.OnlineTrackResult
import com.vibra.shared.domain.model.SavedStream
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import com.vibra.shared.domain.model.StreamValidationStatus
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import kotlinx.datetime.Clock
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
private data class ArchiveSearchResponse(
    val response: ArchiveResponseBody? = null
)

@Serializable
private data class ArchiveResponseBody(
    val docs: List<ArchiveDoc> = emptyList()
)

@Serializable
private data class ArchiveDoc(
    val identifier: String,
    val title: String? = null,
    val creator: String? = null
)

@Serializable
private data class ArchiveMetadataResponse(
    val files: List<ArchiveFile> = emptyList()
)

@Serializable
private data class ArchiveFile(
    val name: String,
    val format: String? = null,
    val length: String? = null
)

class InternetArchiveProvider(
    private val httpClient: HttpClient
) : OnlineMusicProvider {

    override val providerName: String = "Internet Archive"
    override val supportsSearch: Boolean = true

    override suspend fun search(query: String, limit: Int): List<OnlineTrackResult> {
        if (query.isBlank()) return emptyList()
        return runCatching {
            val response: ArchiveSearchResponse = httpClient.get("https://archive.org/advancedsearch.php") {
                parameter("q", "($query) AND mediatype:audio")
                parameter("fl[]", "identifier,title,creator")
                parameter("rows", limit)
                parameter("page", 1)
                parameter("output", "json")
            }.body()

            val docs = response.response?.docs.orEmpty()
            docs.mapNotNull { doc ->
                val streamInfo = resolveFirstPlayableFile(doc.identifier)
                OnlineTrackResult(
                    id = "ia_${doc.identifier}",
                    title = doc.title ?: doc.identifier,
                    artist = doc.creator ?: "Internet Archive",
                    album = "Public Domain / CC",
                    durationMs = streamInfo?.second ?: 0L,
                    artworkUrl = "https://archive.org/services/img/${doc.identifier}",
                    streamUrl = streamInfo?.first,
                    providerName = providerName,
                    isPlayable = streamInfo != null,
                    limitationNote = if (streamInfo == null) "No direct MP3/OGG/FLAC stream found in item" else null
                )
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun resolveFirstPlayableFile(identifier: String): Pair<String, Long>? {
        return runCatching {
            val meta: ArchiveMetadataResponse = httpClient.get("https://archive.org/metadata/$identifier").body()
            val audioFile = meta.files.firstOrNull { file ->
                val lower = file.name.lowercase()
                lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".flac") || lower.endsWith(".m4a")
            } ?: return@runCatching null
            val url = "https://archive.org/download/$identifier/${audioFile.name.replace(" ", "%20")}"
            val durationMs = ((audioFile.length?.toDoubleOrNull() ?: 0.0) * 1000.0).toLong()
            url to durationMs
        }.getOrNull()
    }

    override suspend fun validateAndResolveUrl(url: String): Result<SavedStream> {
        val now = Clock.System.now().toEpochMilliseconds()
        return Result.success(
            SavedStream(
                id = UUID.nameUUIDFromBytes(url.toByteArray()).toString(),
                sourceUrl = url,
                title = url.substringAfterLast('/').substringBeforeLast('.'),
                artist = providerName,
                providerName = providerName,
                lastValidationStatus = StreamValidationStatus.VALID,
                lastValidatedAt = now
            )
        )
    }

    override fun toSong(stream: SavedStream): Song {
        return Song(
            id = "stream_${stream.id}",
            title = stream.title,
            artistName = stream.artist,
            albumTitle = stream.providerName,
            durationMs = stream.durationMs ?: 0L,
            filePath = stream.sourceUrl,
            normalizedPath = stream.sourceUrl.lowercase(),
            artworkUri = stream.artworkUrl,
            sourceType = SourceType.ONLINE_PROVIDER,
            streamUrl = stream.sourceUrl,
            mimeType = stream.mimeType,
            dateAdded = stream.lastValidatedAt
        )
    }
}
