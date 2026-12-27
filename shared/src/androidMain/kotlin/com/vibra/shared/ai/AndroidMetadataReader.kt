package com.vibra.shared.ai

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.vibra.shared.ai.analysis.FileFingerprint
import com.vibra.shared.ai.analysis.MetadataNormalizer
import com.vibra.shared.ai.analysis.PlatformMetadataReader
import com.vibra.shared.ai.models.RawTrackMetadata
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

class AndroidMetadataReader(
    private val context: Context
) : PlatformMetadataReader {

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

        val uri = runCatching {
            if (song.filePath.startsWith("content://") || song.filePath.startsWith("file://")) {
                Uri.parse(song.filePath)
            } else {
                Uri.fromFile(File(song.filePath))
            }
        }.getOrNull() ?: return@withContext unavailable(song, "Invalid track path URI")

        var fileSizeBytes: Long? = null
        var lastModifiedMs: Long? = null
        var mediaStoreGenre: String? = null
        var mediaStoreTrack: Int? = null
        var mediaStoreBitrateKbps: Int? = null
        var mimeType: String? = song.mimeType

        // Query Openable / MediaStore columns when using a content:// URI
        if (uri.scheme == "content") {
            val cols = buildList {
                add(OpenableColumns.SIZE)
                add(MediaStore.Audio.Media.DATE_MODIFIED)
                add(MediaStore.Audio.Media.MIME_TYPE)
                add(MediaStore.Audio.Media.TRACK)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    add(MediaStore.Audio.Media.BITRATE)
                    add(MediaStore.Audio.Media.GENRE)
                }
            }.toTypedArray()

            val queried = runCatching {
                context.contentResolver.query(uri, cols, null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) return@use false
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        fileSizeBytes = cursor.getLong(sizeIdx).takeIf { it > 0L }
                    }
                    val modIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                    if (modIdx >= 0 && !cursor.isNull(modIdx)) {
                        lastModifiedMs = cursor.getLong(modIdx).takeIf { it > 0L }?.let { it * 1000L }
                    }
                    val mimeIdx = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                    if (mimeIdx >= 0 && !cursor.isNull(mimeIdx)) {
                        mimeType = cursor.getString(mimeIdx)?.takeIf { it.isNotBlank() } ?: mimeType
                    }
                    val trackIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                    if (trackIdx >= 0 && !cursor.isNull(trackIdx)) {
                        val rawTrack = cursor.getInt(trackIdx)
                        mediaStoreTrack = (rawTrack % 1000).takeIf { it > 0 }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val brIdx = cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                        if (brIdx >= 0 && !cursor.isNull(brIdx)) {
                            mediaStoreBitrateKbps = (cursor.getInt(brIdx) / 1000).takeIf { it > 0 }
                        }
                        val gIdx = cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
                        if (gIdx >= 0 && !cursor.isNull(gIdx)) {
                            mediaStoreGenre = cursor.getString(gIdx)
                        }
                    }
                    true
                } ?: false
            }.getOrDefault(false)

            if (!queried) {
                return@withContext unavailable(song, "Track URI no longer accessible")
            }
        } else {
            val file = File(uri.path ?: song.filePath)
            if (!file.exists() || !file.canRead()) {
                return@withContext unavailable(song, "Local audio file missing or unreadable")
            }
            fileSizeBytes = file.length().takeIf { it > 0L }
            lastModifiedMs = file.lastModified().takeIf { it > 0L }
        }

        // Compute bounded-memory SHA-256 partial content fingerprint
        val fingerprint: String? = runCatching {
            if (uri.scheme == "content") {
                context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                    val size = (fileSizeBytes ?: pfd.statSize).coerceAtLeast(0L)
                    if (size <= 0L) return@use null
                    fileSizeBytes = size
                    FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                        FileFingerprint.compute(size) { offset, len ->
                            val buf = java.nio.ByteBuffer.allocate(len)
                            channel.position(offset)
                            var totalRead = 0
                            while (totalRead < len) {
                                val r = channel.read(buf)
                                if (r <= 0) break
                                totalRead += r
                            }
                            if (totalRead == len) buf.array() else buf.array().copyOf(totalRead)
                        }
                    }
                }
            } else {
                val file = File(uri.path ?: song.filePath)
                if (!file.exists() || file.length() <= 0L) return@runCatching null
                java.io.RandomAccessFile(file, "r").use { raf ->
                    FileFingerprint.compute(raf.length()) { offset, len ->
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
            }
        }.getOrNull()

        // Extract rich tags via MediaMetadataRetriever
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var genre: String? = mediaStoreGenre ?: song.genre
        var year: Int? = song.year
        var trackNumber: Int? = mediaStoreTrack ?: song.trackNumber
        var durationMs: Long? = song.durationMs
        var bitrateKbps: Int? = mediaStoreBitrateKbps ?: song.bitrateKbps

        val retriever = MediaMetadataRetriever()
        try {
            if (uri.scheme == "content") {
                retriever.setDataSource(context, uri)
            } else {
                retriever.setDataSource(uri.path ?: song.filePath)
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.takeIf { it.isNotBlank() }?.let { album = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.takeIf { it.isNotBlank() }?.let { genre = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.let { y ->
                MetadataNormalizer.parseYear(y)?.let { year = it }
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)?.let { t ->
                MetadataNormalizer.parseTrackNumber(t)?.let { trackNumber = it }
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0L }?.let {
                durationMs = it
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.takeIf { it > 0 }?.let {
                bitrateKbps = it / 1000
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.takeIf { it.isNotBlank() }?.let {
                mimeType = it
            }
        } catch (_: Throwable) {
            // Fall back to MediaStore / existing Song metadata if retriever fails on an exotic container
        } finally {
            runCatching { retriever.release() }
        }

        RawTrackMetadata(
            filePath = song.filePath,
            normalizedPath = song.normalizedPath,
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            year = year,
            trackNumber = trackNumber,
            durationMs = durationMs,
            audioFormat = MetadataNormalizer.detectAudioFormat(song.audioFormat, song.filePath, mimeType),
            mimeType = mimeType,
            fileSizeBytes = fileSizeBytes,
            bitrateKbps = bitrateKbps,
            lastModifiedMs = lastModifiedMs,
            fileFingerprint = fingerprint,
            artworkUri = song.artworkUri,
            isAvailable = true
        )
    }

    private fun unavailable(song: Song, reason: String) = RawTrackMetadata(
        filePath = song.filePath,
        normalizedPath = song.normalizedPath,
        title = song.title,
        artist = song.artistName,
        album = song.albumTitle,
        genre = song.genre,
        year = song.year,
        durationMs = song.durationMs,
        isAvailable = false,
        errorMessage = reason
    )
}
