package com.vibra.shared.scanner

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.vibra.shared.domain.interfaces.DeviceMediaScanner
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.interfaces.ScanProgress
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import java.io.File
import java.util.UUID

class AndroidMediaScanner(
    private val context: Context,
    private val musicRepository: MusicRepository,
    private val themeRepository: ThemeRepository
) : DeviceMediaScanner {

    private val _scanProgress = MutableStateFlow(ScanProgress())
    override val scanProgress: Flow<ScanProgress> = _scanProgress.asStateFlow()

    @Volatile
    private var scanCancelled = false

    private val audioExtensions = setOf("mp3", "wav", "flac", "aac", "m4a", "ogg", "opus")

    override suspend fun cancelScan() {
        scanCancelled = true
        _scanProgress.value = _scanProgress.value.copy(isScanning = false, error = null)
    }

    override suspend fun scanDefaultLocations(): List<Song> = withContext(Dispatchers.IO) {
        scanCancelled = false
        _scanProgress.value = ScanProgress(isScanning = true, scannedCount = 0)
        val discovered = mutableListOf<Song>()
        val now = Clock.System.now().toEpochMilliseconds()

        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.YEAR)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.DATE_MODIFIED)
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
                add(MediaStore.Audio.Media.GENRE)
            }
        }.toTypedArray()

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val dateModCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                val bitrateCol = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                } else -1
                val genreCol = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
                } else -1

                while (cursor.moveToNext()) {
                    if (scanCancelled) break
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol) ?: "Unknown Title"
                    val artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" } ?: "Unknown Artist"
                    val album = cursor.getString(albumCol) ?: "Unknown Album"
                    val albumId = cursor.getLong(albumIdCol)
                    val duration = cursor.getLong(durationCol).coerceAtLeast(0L)
                    val filePath = cursor.getString(dataCol) ?: continue
                    val year = cursor.getInt(yearCol).takeIf { it > 0 }
                    val mimeType = cursor.getString(mimeCol)
                    val trackNum = if (trackCol >= 0 && !cursor.isNull(trackCol)) {
                        (cursor.getInt(trackCol) % 1000).takeIf { it > 0 }
                    } else null
                    val fileSize = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) {
                        cursor.getLong(sizeCol).takeIf { it > 0L }
                    } else null
                    val lastMod = if (dateModCol >= 0 && !cursor.isNull(dateModCol)) {
                        cursor.getLong(dateModCol).takeIf { it > 0L }?.let { it * 1000L }
                    } else null
                    val bitrateKbps = if (bitrateCol >= 0 && !cursor.isNull(bitrateCol)) {
                        (cursor.getInt(bitrateCol) / 1000).takeIf { it > 0 }
                    } else null
                    val genre = if (genreCol >= 0 && !cursor.isNull(genreCol)) {
                        com.vibra.shared.ai.analysis.MetadataNormalizer.cleanGenre(cursor.getString(genreCol))
                    } else null
                    val format = com.vibra.shared.ai.analysis.MetadataNormalizer.detectAudioFormat(null, filePath, mimeType)

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    ).toString()

                    val artworkUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"),
                        albumId
                    ).toString()

                    discovered.add(
                        Song(
                            id = "ms_$id",
                            title = title,
                            artistName = artist,
                            albumTitle = album,
                            durationMs = duration,
                            genre = genre,
                            year = year,
                            filePath = contentUri,
                            normalizedPath = filePath.lowercase(),
                            artworkUri = artworkUri,
                            sourceType = SourceType.LOCAL,
                            mimeType = mimeType,
                            dateAdded = now,
                            trackNumber = trackNum,
                            fileSizeBytes = fileSize,
                            bitrateKbps = bitrateKbps,
                            audioFormat = format,
                            lastModifiedMs = lastMod,
                            isAvailable = true
                        )
                    )
                    _scanProgress.value = ScanProgress(
                        isScanning = true,
                        scannedCount = discovered.size,
                        currentFile = title
                    )
                }
            }
        }.onFailure { err ->
            _scanProgress.value = ScanProgress(isScanning = false, error = err.message)
        }

        for (folderUri in getWatchedFolders()) {
            if (scanCancelled) break
            discovered += scanSafTree(Uri.parse(folderUri), now)
        }

        if (discovered.isNotEmpty()) {
            musicRepository.upsertSongs(discovered)
        }
        _scanProgress.value = ScanProgress(isScanning = false, scannedCount = discovered.size)
        discovered
    }

    override suspend fun scanFolder(folderPath: String): List<Song> = withContext(Dispatchers.IO) {
        if (!folderPath.startsWith("content://")) {
            return@withContext scanDefaultLocations()
        }
        scanCancelled = false
        _scanProgress.value = ScanProgress(isScanning = true, scannedCount = 0)
        val now = Clock.System.now().toEpochMilliseconds()
        val songs = scanSafTree(Uri.parse(folderPath), now)
        if (songs.isNotEmpty()) {
            musicRepository.upsertSongs(songs)
        }
        _scanProgress.value = ScanProgress(isScanning = false, scannedCount = songs.size)
        songs
    }

    private fun scanSafTree(treeUri: Uri, timestamp: Long): List<Song> {
        val result = mutableListOf<Song>()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val queue = ArrayDeque<String>()
        queue.add(rootDocId)

        while (queue.isNotEmpty()) {
            if (scanCancelled) break
            val docId = queue.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            runCatching {
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)

                    while (cursor.moveToNext()) {
                        val childId = cursor.getString(idCol)
                        val name = cursor.getString(nameCol) ?: ""
                        val mime = cursor.getString(mimeCol) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.add(childId)
                        } else if (mime.startsWith("audio/") || name.substringAfterLast('.', "").lowercase() in audioExtensions) {
                            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                            extractSafMetadata(fileUri, name, mime, timestamp)?.let { song ->
                                result.add(song)
                                _scanProgress.value = ScanProgress(
                                    isScanning = true,
                                    scannedCount = result.size,
                                    currentFile = song.title
                                )
                            }
                        }
                    }
                }
            }
        }
        return result
    }

    private fun extractSafMetadata(uri: Uri, displayName: String, mimeType: String, timestamp: Long): Song? {
        return runCatching {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() } ?: displayName.substringBeforeLast('.')
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() } ?: "Unknown Album"
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
            val year = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)?.toIntOrNull()
            val trackNumber = com.vibra.shared.ai.analysis.MetadataNormalizer.parseTrackNumber(
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
            )
            val bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()?.takeIf { it > 0 }?.div(1000)
            val audioFormat = com.vibra.shared.ai.analysis.MetadataNormalizer.detectAudioFormat(null, displayName, mimeType)
            val artBytes = retriever.embeddedPicture
            retriever.release()

            var artworkUri: String? = null
            if (artBytes != null) {
                val artDir = File(context.cacheDir, "artwork")
                if (!artDir.exists()) artDir.mkdirs()
                val artFile = File(artDir, "${album.hashCode()}_${artist.hashCode()}.jpg")
                if (!artFile.exists()) artFile.writeBytes(artBytes)
                artworkUri = Uri.fromFile(artFile).toString()
            }

            val uriStr = uri.toString()
            Song(
                id = UUID.nameUUIDFromBytes(uriStr.toByteArray()).toString(),
                title = title,
                artistName = artist,
                albumTitle = album,
                durationMs = durationMs,
                genre = genre,
                year = year,
                filePath = uriStr,
                normalizedPath = uriStr.lowercase(),
                artworkUri = artworkUri,
                sourceType = SourceType.LOCAL,
                mimeType = mimeType,
                dateAdded = timestamp,
                trackNumber = trackNumber,
                bitrateKbps = bitrateKbps,
                audioFormat = audioFormat,
                isAvailable = true
            )
        }.getOrNull()
    }

    override suspend fun addWatchedFolder(folderPath: String) {
        val current = getWatchedFolders().toMutableSet()
        current.add(folderPath)
        themeRepository.setSetting("watched_folders", current.joinToString("\n"))
    }

    override suspend fun getWatchedFolders(): List<String> {
        val raw = themeRepository.getSetting("watched_folders") ?: return emptyList()
        return raw.split("\n").filter { it.isNotBlank() }
    }

    override suspend fun removeWatchedFolder(folderPath: String) {
        val current = getWatchedFolders().toMutableSet()
        current.remove(folderPath)
        themeRepository.setSetting("watched_folders", current.joinToString("\n"))
    }
}
