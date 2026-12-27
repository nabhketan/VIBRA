package com.vibra.shared.ai

import com.vibra.shared.ai.analysis.FileFingerprint
import com.vibra.shared.ai.analysis.MetadataNormalizer
import com.vibra.shared.ai.analysis.PlatformMetadataReader
import com.vibra.shared.ai.models.RawTrackMetadata
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.io.RandomAccessFile
import java.util.logging.Level
import java.util.logging.Logger

class WindowsMetadataReader : PlatformMetadataReader {

    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    override suspend fun readMetadata(song: Song): RawTrackMetadata = withContext(Dispatchers.IO) {
        if (song.sourceType != SourceType.LOCAL) {
            return@withContext RawTrackMetadata(
                filePath = song.filePath,
                normalizedPath = song.normalizedPath,
                title = song.title,
                artist = song.artistName,
                album = song.albumTitle,
                genre = song.genre,
                year = song.year,
                trackNumber = song.trackNumber,
                durationMs = song.durationMs,
                audioFormat = MetadataNormalizer.detectAudioFormat(song.audioFormat, song.streamUrl ?: song.filePath, song.mimeType),
                mimeType = song.mimeType,
                fileSizeBytes = song.fileSizeBytes,
                bitrateKbps = song.bitrateKbps,
                artworkUri = song.artworkUri,
                isAvailable = true
            )
        }

        val file = File(song.filePath)
        if (!file.exists() || !file.isFile || !file.canRead()) {
            return@withContext RawTrackMetadata(
                filePath = song.filePath,
                normalizedPath = song.normalizedPath,
                title = song.title,
                artist = song.artistName,
                album = song.albumTitle,
                genre = song.genre,
                year = song.year,
                durationMs = song.durationMs,
                isAvailable = false,
                errorMessage = "File not found or unreadable: ${song.filePath}"
            )
        }

        val fileSizeBytes = file.length()
        val lastModifiedMs = file.lastModified().takeIf { it > 0L }
        val normalizedPath = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)

        val fingerprint = runCatching {
            if (fileSizeBytes <= 0L) null
            else RandomAccessFile(file, "r").use { raf ->
                FileFingerprint.compute(fileSizeBytes) { offset, len ->
                    val arr = ByteArray(len)
                    raf.seek(offset)
                    var total = 0
                    while (total < len) {
                        val r = raf.read(arr, total, len - total)
                        if (r <= 0) break
                        total += r
                    }
                    if (total == len) arr else arr.copyOf(total)
                }
            }
        }.getOrNull()

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var genre: String? = song.genre
        var year: Int? = song.year
        var trackNumber: Int? = song.trackNumber
        var durationMs: Long? = song.durationMs
        var bitrateKbps: Int? = song.bitrateKbps
        var rawFormat: String? = song.audioFormat
        var artworkUri: String? = song.artworkUri

        runCatching {
            val audioFile = AudioFileIO.read(file)
            val header = audioFile.audioHeader
            if (header.trackLength > 0) {
                durationMs = header.trackLength * 1000L
            }
            if (header.bitRateAsNumber > 0L) {
                bitrateKbps = header.bitRateAsNumber.toInt()
            }
            header.format?.takeIf { it.isNotBlank() }?.let { rawFormat = it }
            audioFile.tag?.let { tag ->
                tag.getFirst(FieldKey.TITLE).takeIf { it.isNotBlank() }?.let { title = it }
                tag.getFirst(FieldKey.ARTIST).takeIf { it.isNotBlank() }?.let { artist = it }
                tag.getFirst(FieldKey.ALBUM).takeIf { it.isNotBlank() }?.let { album = it }
                tag.getFirst(FieldKey.GENRE).takeIf { it.isNotBlank() }?.let { genre = it }
                MetadataNormalizer.parseYear(tag.getFirst(FieldKey.YEAR))?.let { year = it }
                MetadataNormalizer.parseTrackNumber(tag.getFirst(FieldKey.TRACK))?.let { trackNumber = it }
                if (artworkUri == null) {
                    val artwork = tag.firstArtwork
                    if (artwork != null) {
                        val artDir = File(System.getProperty("user.home"), ".vibra/artwork")
                        if (!artDir.exists()) artDir.mkdirs()
                        val cacheKey = MetadataNormalizer.stableEntityId(
                            "art",
                            "${album.orEmpty()}_${artist.orEmpty()}_${file.parentFile?.absolutePath.orEmpty()}"
                        )
                        val artFile = File(artDir, "$cacheKey.jpg")
                        if (!artFile.exists()) {
                            artFile.writeBytes(artwork.binaryData)
                        }
                        artworkUri = artFile.toURI().toString()
                    }
                }
            }
        }

        RawTrackMetadata(
            filePath = file.absolutePath,
            normalizedPath = normalizedPath,
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            year = year,
            trackNumber = trackNumber,
            durationMs = durationMs,
            audioFormat = MetadataNormalizer.detectAudioFormat(rawFormat, file.absolutePath, song.mimeType),
            mimeType = song.mimeType,
            fileSizeBytes = fileSizeBytes.takeIf { it > 0L },
            bitrateKbps = bitrateKbps,
            lastModifiedMs = lastModifiedMs,
            fileFingerprint = fingerprint,
            artworkUri = artworkUri,
            isAvailable = true
        )
    }
}
