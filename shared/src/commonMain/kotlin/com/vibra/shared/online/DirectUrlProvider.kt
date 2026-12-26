package com.vibra.shared.online

import com.vibra.shared.domain.interfaces.OnlineMusicProvider
import com.vibra.shared.domain.interfaces.OnlineTrackResult
import com.vibra.shared.domain.model.SavedStream
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import com.vibra.shared.domain.model.StreamValidationStatus
import kotlinx.datetime.Clock
import java.util.UUID

class DirectUrlProvider(
    private val urlValidator: UrlValidator
) : OnlineMusicProvider {

    override val providerName: String = "Direct URL"
    override val supportsSearch: Boolean = false

    override suspend fun search(query: String, limit: Int): List<OnlineTrackResult> = emptyList()

    override suspend fun validateAndResolveUrl(url: String): Result<SavedStream> {
        val trimmed = url.trim()
        val validation = urlValidator.validateAudioUrl(trimmed)
        if (!validation.isValid) {
            return Result.failure(IllegalArgumentException(validation.errorMessage ?: "Invalid audio URL"))
        }

        val guessedTitle = trimmed.substringAfterLast('/')
            .substringBefore('?')
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .takeIf { it.isNotBlank() } ?: "Online Stream"

        val now = Clock.System.now().toEpochMilliseconds()
        return Result.success(
            SavedStream(
                id = UUID.nameUUIDFromBytes(trimmed.toByteArray()).toString(),
                sourceUrl = trimmed,
                title = guessedTitle,
                artist = "Online Stream",
                providerName = providerName,
                lastValidationStatus = StreamValidationStatus.VALID,
                lastValidatedAt = now,
                mimeType = validation.mimeType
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
            sourceType = SourceType.ONLINE_URL,
            streamUrl = stream.sourceUrl,
            mimeType = stream.mimeType,
            dateAdded = stream.lastValidatedAt
        )
    }
}
