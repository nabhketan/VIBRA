package com.vibra.shared.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class SourceType {
    LOCAL,
    ONLINE_URL,
    ONLINE_PROVIDER,
    WIRELESS_PHONE
}

@Serializable
data class Song(
    val id: String,
    val title: String,
    val artistId: String? = null,
    val artistName: String,
    val albumId: String? = null,
    val albumTitle: String,
    val durationMs: Long,
    val genre: String? = null,
    val year: Int? = null,
    val filePath: String,
    val normalizedPath: String,
    val artworkUri: String? = null,
    val sourceType: SourceType = SourceType.LOCAL,
    val streamUrl: String? = null,
    val mimeType: String? = null,
    val dateAdded: Long,
    val playCount: Long = 0,
    val lastPlayedAt: Long? = null,
    val isFavorite: Boolean = false,
    val trackNumber: Int? = null,
    val fileSizeBytes: Long? = null,
    val bitrateKbps: Int? = null,
    val audioFormat: String? = null,
    val fileFingerprint: String? = null,
    val lastModifiedMs: Long? = null,
    val isAvailable: Boolean = true,
    val normalizedTitle: String? = null,
    val normalizedArtist: String? = null,
    val normalizedAlbum: String? = null,
    val metadataQuality: Float = 0f,
    val albumArtist: String? = null,
    val discNumber: Int? = null,
    val composer: String? = null
)

@Serializable
data class Artist(
    val id: String,
    val name: String,
    val artworkUri: String? = null
)

@Serializable
data class Album(
    val id: String,
    val title: String,
    val artistId: String? = null,
    val year: Int? = null,
    val artworkUri: String? = null
)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val description: String = "",
    val artworkUri: String? = null,
    val isSmart: Boolean = false,
    val smartRuleJson: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val trackCount: Int = 0
)

@Serializable
enum class RepeatMode {
    OFF,
    ONE,
    ALL
}

@Serializable
data class ABLoopState(
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
    val isActive: Boolean = false
)

@Serializable
data class PlaybackState(
    val currentSong: Song? = null,
    val queue: List<Song> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val volume: Float = 1.0f,
    val volumeBoostPercent: Int = 100,
    val playbackSpeed: Float = 1.0f,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val abLoop: ABLoopState = ABLoopState(),
    val error: String? = null
)

@Serializable
enum class LyricsFormat {
    LRC,
    PLAIN
}

@Serializable
data class LyricLine(
    val timestampMs: Long?,
    val text: String
)

@Serializable
data class LyricsData(
    val id: String,
    val songId: String,
    val format: LyricsFormat,
    val content: String,
    val lines: List<LyricLine>,
    val source: String = "MANUAL",
    val updatedAt: Long,
    val filePath: String? = null,
    val syncStatus: String = "UNSYNCED"
)

@Serializable
enum class StreamValidationStatus {
    VALID,
    INVALID,
    UNREACHABLE,
    UNSUPPORTED_WEBPAGE
}

@Serializable
data class SavedStream(
    val id: String,
    val sourceUrl: String,
    val title: String,
    val artist: String = "Unknown Artist",
    val artworkUrl: String? = null,
    val durationMs: Long? = null,
    val providerName: String = "Direct URL",
    val lastValidationStatus: StreamValidationStatus = StreamValidationStatus.VALID,
    val lastValidatedAt: Long,
    val mimeType: String? = null
)

@Serializable
enum class ThemeMode {
    DYNAMIC_ALBUM_ART,
    AMOLED_BLACK,
    DARK,
    LIGHT,
    CUSTOM_COLOR,
    GRADIENT,
    MINIMAL
}

@Serializable
data class ThemePreset(
    val id: String,
    val name: String,
    val mode: ThemeMode,
    val accentColorHex: String = "#FF6C5CE7",
    val backgroundHex: String = "#FF0F0F14",
    val transparency: Float = 1.0f,
    val blurRadius: Float = 16.0f,
    val cornerRadius: Float = 16.0f,
    val artworkSize: Float = 1.0f,
    val fontScale: Float = 1.0f,
    val animationsEnabled: Boolean = true,
    val isCustom: Boolean = false
)

@Serializable
enum class WallpaperStyle {
    ORIGINAL_ARTWORK,
    BLURRED_ARTWORK,
    GRADIENT,
    ARTISTIC,
    MINIMALIST,
    ARTWORK_WITH_INFO
}

@Serializable
enum class WallpaperChangeFrequency {
    DISABLED,
    EVERY_SONG,
    ON_ALBUM_CHANGE
}

@Serializable
enum class ArtworkPresentationStyle {
    ROUNDED_CARD,
    VINYL_DISC,
    FULL_BLEED,
    FRAMED_MINIMAL
}

@Serializable
data class WidgetState(
    val songTitle: String = "Not Playing",
    val artistName: String = "VIBRA",
    val artworkUri: String? = null,
    val isPlaying: Boolean = false,
    val accentColorHex: String = "#FF6C5CE7",
    val backgroundColorHex: String = "#FF0F0F14"
)
