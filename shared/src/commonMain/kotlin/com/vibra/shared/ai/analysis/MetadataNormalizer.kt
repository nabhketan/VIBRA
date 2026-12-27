package com.vibra.shared.ai.analysis

import com.vibra.shared.ai.models.NormalizedTrackMetadata
import com.vibra.shared.ai.models.RawTrackMetadata
import com.vibra.shared.domain.model.Song

object MetadataNormalizer {

    const val UNKNOWN_TITLE = "Unknown Title"
    const val UNKNOWN_ARTIST = "Unknown Artist"
    const val UNKNOWN_ALBUM = "Unknown Album"

    private val junkTokens = setOf(
        "<unknown>", "unknown", "unknown artist", "unknown album", "unknown title",
        "various", "n/a", "na", "none", "null", "untitled", "no artist", "no album", "-"
    )

    private val supportedFormats = setOf(
        "MP3", "FLAC", "WAV", "AAC", "M4A", "OGG", "OPUS", "ALAC", "WMA", "WEBM", "AIFF"
    )

    private val leadingTrackPrefixRegex = Regex("^\\s*\\d{1,3}\\s*[-._)]\\s*")
    private val whitespaceRegex = Regex("\\s+")
    private val nonWordKeyRegex = Regex("[^\\p{L}\\p{N}\\s]+")
    private val trackNumberRegex = Regex("^\\s*(\\d+)")
    private val yearRegex = Regex("(19\\d{2}|20\\d{2}|2100)")

    fun normalize(existingSong: Song, raw: RawTrackMetadata): NormalizedTrackMetadata {
        val rawFileStem = raw.filePath.substringAfterLast('/').substringAfterLast('\\')
            .substringBeforeLast('.')
        val existingLooksLikeFilename = existingSong.title.equals(rawFileStem, ignoreCase = true)
        val cleanTitle = cleanTitle(raw.title)
            ?: (if (!existingLooksLikeFilename) cleanTitle(existingSong.title) else null)
            ?: titleFromPath(raw.filePath)
            ?: cleanTitle(existingSong.title)
            ?: UNKNOWN_TITLE

        val cleanArtist = cleanTag(raw.artist)
            ?: cleanTag(existingSong.artistName)
            ?: UNKNOWN_ARTIST

        val cleanAlbum = cleanTag(raw.album)
            ?: cleanTag(existingSong.albumTitle)
            ?: UNKNOWN_ALBUM

        val cleanGenre = cleanGenre(raw.genre) ?: cleanGenre(existingSong.genre)
        val cleanYear = normalizeYear(raw.year) ?: normalizeYear(existingSong.year)
        val cleanTrackNo = raw.trackNumber?.takeIf { it in 1..999 } ?: existingSong.trackNumber?.takeIf { it in 1..999 }
        val durationMs = (raw.durationMs?.takeIf { it > 0L } ?: existingSong.durationMs).coerceAtLeast(0L)
        val mimeType = raw.mimeType?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: existingSong.mimeType
        val audioFormat = detectAudioFormat(raw.audioFormat, raw.filePath, mimeType)
        val fileSizeBytes = raw.fileSizeBytes?.takeIf { it > 0L } ?: existingSong.fileSizeBytes
        val bitrateKbps = raw.bitrateKbps?.takeIf { it in 8..10_000 } ?: existingSong.bitrateKbps
        val lastModifiedMs = raw.lastModifiedMs?.takeIf { it > 0L } ?: existingSong.lastModifiedMs
        val fingerprint = raw.fileFingerprint?.takeIf { it.isNotBlank() } ?: existingSong.fileFingerprint
        val artworkUri = raw.artworkUri?.takeIf { it.isNotBlank() } ?: existingSong.artworkUri

        val normTitle = normalizeKey(cleanTitle)
        val normArtist = normalizeKey(cleanArtist)
        val normAlbum = normalizeKey(cleanAlbum)
        val normGenre = cleanGenre?.let { normalizeKey(it) }

        val missing = mutableListOf<String>()
        if (cleanTitle == UNKNOWN_TITLE) missing += "title"
        if (cleanArtist == UNKNOWN_ARTIST) missing += "artist"
        if (cleanAlbum == UNKNOWN_ALBUM) missing += "album"
        if (durationMs <= 0L) missing += "duration"
        if (cleanGenre == null) missing += "genre"
        if (cleanYear == null) missing += "year"
        if (cleanTrackNo == null) missing += "trackNumber"
        if (artworkUri == null) missing += "artwork"
        if (bitrateKbps == null) missing += "bitrate"
        if (fingerprint == null && existingSong.sourceType == com.vibra.shared.domain.model.SourceType.LOCAL) {
            missing += "fingerprint"
        }

        val qualityScore = computeQualityScore(
            hasTitle = cleanTitle != UNKNOWN_TITLE,
            hasArtist = cleanArtist != UNKNOWN_ARTIST,
            hasAlbum = cleanAlbum != UNKNOWN_ALBUM,
            hasDuration = durationMs > 0L,
            hasGenre = cleanGenre != null,
            hasYear = cleanYear != null,
            hasTrackNumber = cleanTrackNo != null,
            hasArtwork = artworkUri != null,
            hasBitrate = bitrateKbps != null,
            hasFingerprint = fingerprint != null
        )

        return NormalizedTrackMetadata(
            songId = existingSong.id,
            title = cleanTitle,
            normalizedTitle = normTitle,
            artistName = cleanArtist,
            normalizedArtist = normArtist,
            albumTitle = cleanAlbum,
            normalizedAlbum = normAlbum,
            genre = cleanGenre,
            normalizedGenre = normGenre,
            year = cleanYear,
            trackNumber = cleanTrackNo,
            durationMs = durationMs,
            audioFormat = audioFormat,
            mimeType = mimeType,
            fileSizeBytes = fileSizeBytes,
            bitrateKbps = bitrateKbps,
            filePath = raw.filePath,
            normalizedPath = normalizePath(raw.normalizedPath),
            fileFingerprint = fingerprint,
            lastModifiedMs = lastModifiedMs,
            artworkUri = artworkUri,
            sourceType = existingSong.sourceType,
            isAvailable = raw.isAvailable,
            metadataQualityScore = qualityScore,
            missingFields = missing
        )
    }

    fun cleanTag(value: String?): String? {
        if (value == null) return null
        val cleaned = value
            .replace("\u0000", "")
            .replace("\uFEFF", "")
            .replace("\u200B", "")
            .replace(whitespaceRegex, " ")
            .trim()
        if (cleaned.isEmpty()) return null
        if (cleaned.lowercase() in junkTokens) return null
        return cleaned
    }

    fun cleanTitle(value: String?): String? {
        val cleaned = cleanTag(value) ?: return null
        val stripped = cleaned.replace('_', ' ').replace(whitespaceRegex, " ").trim()
        return stripped.takeIf { it.isNotEmpty() && it.lowercase() !in junkTokens }
    }

    fun titleFromPath(filePath: String): String? {
        if (filePath.startsWith("http://", true) || filePath.startsWith("https://", true)) {
            val seg = filePath.substringBefore('?').substringAfterLast('/')
            return cleanTitle(seg.substringBeforeLast('.', seg))
        }
        val fileName = filePath.substringAfterLast('/').substringAfterLast('\\')
        val base = fileName.substringBeforeLast('.', fileName)
        val withoutTrack = base.replace(leadingTrackPrefixRegex, "")
        return cleanTitle(withoutTrack) ?: cleanTitle(base)
    }

    fun cleanGenre(value: String?): String? {
        val tag = cleanTag(value) ?: return null
        // Handle ID3v1 numeric genre wrapper like "(17)Rock" or "(13)"
        val cleaned = tag.replace(Regex("^\\(\\d+\\)\\s*"), "").trim()
        if (cleaned.isEmpty() || cleaned.all { it.isDigit() }) return null
        val firstToken = cleaned.split(';', '/', ',').firstOrNull()?.trim().orEmpty()
        if (firstToken.isEmpty() || firstToken.lowercase() in junkTokens) return null
        return firstToken.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }

    fun parseTrackNumber(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val match = trackNumberRegex.find(raw) ?: return null
        return match.groupValues[1].toIntOrNull()?.takeIf { it in 1..999 }
    }

    fun normalizeYear(year: Int?): Int? = year?.takeIf { it in 1900..2100 }

    fun parseYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        return yearRegex.find(raw)?.groupValues?.get(1)?.toIntOrNull()
    }

    fun normalizePath(path: String): String {
        val trimmed = path.trim()
        return if (trimmed.startsWith("content://", true) ||
            trimmed.startsWith("http://", true) ||
            trimmed.startsWith("https://", true)
        ) {
            trimmed.lowercase()
        } else {
            trimmed.replace('/', '\\').trimEnd('\\').lowercase()
        }
    }

    fun normalizeKey(value: String): String {
        return value
            .lowercase()
            .replace('&', ' ')
            .replace(nonWordKeyRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
    }

    fun detectAudioFormat(rawFormat: String?, filePath: String, mimeType: String?): String {
        val fmtUpper = rawFormat?.trim()?.uppercase()?.replace("MPEG-1 LAYER 3", "MP3")?.replace("MPEG-4", "M4A")
        if (fmtUpper != null) {
            supportedFormats.firstOrNull { fmtUpper.contains(it) }?.let { return it }
        }
        val ext = filePath.substringBefore('?').substringAfterLast('.', "").uppercase()
        if (ext in supportedFormats) return ext
        return when (mimeType?.lowercase()) {
            "audio/mpeg", "audio/mp3" -> "MP3"
            "audio/flac", "audio/x-flac" -> "FLAC"
            "audio/wav", "audio/x-wav", "audio/wave" -> "WAV"
            "audio/aac", "audio/aacp" -> "AAC"
            "audio/mp4", "audio/x-m4a", "audio/m4a" -> "M4A"
            "audio/ogg", "application/ogg" -> "OGG"
            "audio/opus" -> "OPUS"
            "audio/webm" -> "WEBM"
            "audio/x-ms-wma" -> "WMA"
            else -> "UNKNOWN"
        }
    }

    fun stableEntityId(prefix: String, normalizedKey: String): String {
        val key = normalizedKey.ifBlank { "unknown" }
        val hash = Sha256.hashHex("$prefix:$key").take(16)
        return "${prefix}_$hash"
    }

    fun computeQualityScore(
        hasTitle: Boolean,
        hasArtist: Boolean,
        hasAlbum: Boolean,
        hasDuration: Boolean,
        hasGenre: Boolean,
        hasYear: Boolean,
        hasTrackNumber: Boolean,
        hasArtwork: Boolean,
        hasBitrate: Boolean,
        hasFingerprint: Boolean
    ): Float {
        var score = 0f
        if (hasTitle) score += 0.20f
        if (hasArtist) score += 0.16f
        if (hasAlbum) score += 0.10f
        if (hasDuration) score += 0.10f
        if (hasGenre) score += 0.10f
        if (hasYear) score += 0.06f
        if (hasTrackNumber) score += 0.04f
        if (hasArtwork) score += 0.08f
        if (hasBitrate) score += 0.06f
        if (hasFingerprint) score += 0.10f
        return score.coerceIn(0f, 1f)
    }
}
