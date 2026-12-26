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

    private val audioExtensions = setOf("mp3", "wav", "flac", "aac", "m4a", "ogg", "opus")

    override suspend fun scanDefaultLocations(): List<Song> = withContext(Dispatchers.IO) {
        _scanProgress.value = ScanProgress(isScanning = true, scannedCount = 0)
        val discovered = mutableListOf<Song>()
        val now = Clock.System.now().toEpochMilliseconds()

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.MIME_TYPE
        )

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

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val title = cursor.getString(titleCol) ?: "Unknown Title"
                    val artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" } ?: "Unknown Artist"
                    val album = cursor.getString(albumCol) ?: "Unknown Album"
                    val albumId = cursor.getLong(albumIdCol)
                    val duration = cursor.getLong(durationCol).coerceAtLeast(0L)
                    val filePath = cursor.getString(dataCol) ?: continue
                    val year = cursor.getInt(yearCol).takeIf { it > 0 }
                    val mimeType = cursor.getString(mimeCol)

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
                            year = year,
                            filePath = contentUri,
                            normalizedPath = filePath.lowercase(),
                            artworkUri = artworkUri,
                            sourceType = SourceType.LOCAL,
                            mimeType = mimeType,
                            dateAdded = now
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
                dateAdded = timestamp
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
