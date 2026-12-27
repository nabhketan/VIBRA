package com.vibra.shared.scanner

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
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger

class WindowsMediaScanner(
    private val musicRepository: MusicRepository,
    private val themeRepository: ThemeRepository
) : DeviceMediaScanner {

    private val _scanProgress = MutableStateFlow(ScanProgress())
    override val scanProgress: Flow<ScanProgress> = _scanProgress.asStateFlow()

    @Volatile
    private var scanCancelled = false

    private val supportedExtensions = setOf("mp3", "wav", "flac", "aac", "m4a", "ogg", "opus")

    init {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    override suspend fun cancelScan() {
        scanCancelled = true
        _scanProgress.value = _scanProgress.value.copy(isScanning = false, error = null)
    }

    override suspend fun scanDefaultLocations(): List<Song> {
        val folders = getWatchedFolders().ifEmpty {
            val userMusic = File(System.getProperty("user.home"), "Music")
            if (userMusic.exists() && userMusic.isDirectory) {
                listOf(userMusic.absolutePath)
            } else {
                emptyList()
            }
        }
        val allSongs = mutableListOf<Song>()
        for (folder in folders) {
            if (scanCancelled) break
            allSongs += scanFolder(folder)
        }
        return allSongs
    }

    override suspend fun scanFolder(folderPath: String): List<Song> = withContext(Dispatchers.IO) {
        val root = File(folderPath)
        if (!root.exists() || !root.isDirectory) {
            _scanProgress.value = ScanProgress(isScanning = false, error = "Folder not found: $folderPath")
            return@withContext emptyList()
        }

        scanCancelled = false
        _scanProgress.value = ScanProgress(isScanning = true, scannedCount = 0)
        val discovered = mutableListOf<Song>()
        val now = Clock.System.now().toEpochMilliseconds()

        root.walkTopDown()
            .onEnter { dir -> !dir.name.startsWith(".") && dir.canRead() }
            .filter { it.isFile && it.extension.lowercase() in supportedExtensions }
            .forEach { file ->
                if (scanCancelled) return@forEach
                val song = extractMetadata(file, now)
                if (song != null) {
                    discovered.add(song)
                    _scanProgress.value = ScanProgress(
                        isScanning = true,
                        scannedCount = discovered.size,
                        currentFile = file.name
                    )
                }
            }

        if (discovered.isNotEmpty() && !scanCancelled) {
            musicRepository.upsertSongs(discovered)
        }
        _scanProgress.value = ScanProgress(isScanning = false, scannedCount = discovered.size)
        discovered
    }

    private fun extractMetadata(file: File, timestamp: Long): Song? {
        return runCatching {
            val normalizedPath = file.canonicalPath.lowercase()
            var title = file.nameWithoutExtension
            var artist = "Unknown Artist"
            var album = "Unknown Album"
            var durationMs = 0L
            var genre: String? = null
            var year: Int? = null
            var trackNumber: Int? = null
            var bitrateKbps: Int? = null
            var rawFormat: String? = null
            var artworkUri: String? = null
            val fileSizeBytes = file.length().takeIf { it > 0L }
            val lastModifiedMs = file.lastModified().takeIf { it > 0L }

            runCatching {
                val audioFile = AudioFileIO.read(file)
                val header = audioFile.audioHeader
                durationMs = (header.trackLength * 1000L).coerceAtLeast(0L)
                if (header.bitRateAsNumber > 0L) bitrateKbps = header.bitRateAsNumber.toInt()
                header.format?.takeIf { it.isNotBlank() }?.let { rawFormat = it }
                audioFile.tag?.let { tag ->
                    tag.getFirst(FieldKey.TITLE).takeIf { it.isNotBlank() }?.let { title = it }
                    tag.getFirst(FieldKey.ARTIST).takeIf { it.isNotBlank() }?.let { artist = it }
                    tag.getFirst(FieldKey.ALBUM).takeIf { it.isNotBlank() }?.let { album = it }
                    tag.getFirst(FieldKey.GENRE).takeIf { it.isNotBlank() }?.let { genre = it }
                    com.vibra.shared.ai.analysis.MetadataNormalizer.parseYear(tag.getFirst(FieldKey.YEAR))?.let { year = it }
                    com.vibra.shared.ai.analysis.MetadataNormalizer.parseTrackNumber(tag.getFirst(FieldKey.TRACK))?.let { trackNumber = it }
                    val artwork = tag.firstArtwork
                    if (artwork != null) {
                        val artDir = File(System.getProperty("user.home"), ".vibra/artwork")
                        if (!artDir.exists()) artDir.mkdirs()
                        val cacheKey = "${album}_${artist}_${file.parentFile?.absolutePath ?: ""}".hashCode()
                        val artFile = File(artDir, "$cacheKey.jpg")
                        if (!artFile.exists()) {
                            artFile.writeBytes(artwork.binaryData)
                        }
                        artworkUri = artFile.toURI().toString()
                    }
                }
            }

            // Fallback: check folder cover images (cover.jpg, folder.jpg, album.jpg, front.jpg, etc.)
            if (artworkUri == null) {
                val parent = file.parentFile
                if (parent != null && parent.isDirectory) {
                    val coverNames = setOf("cover.jpg", "folder.jpg", "album.jpg", "front.jpg", "artwork.jpg", "cover.png", "folder.png")
                    val coverFile = parent.listFiles()?.firstOrNull { it.isFile && it.name.lowercase() in coverNames }
                    if (coverFile != null) {
                        artworkUri = coverFile.toURI().toString()
                    }
                }
            }

            Song(
                id = UUID.nameUUIDFromBytes(normalizedPath.toByteArray()).toString(),
                title = title,
                artistName = artist,
                albumTitle = album,
                durationMs = durationMs,
                genre = genre,
                year = year,
                filePath = file.absolutePath,
                normalizedPath = normalizedPath,
                artworkUri = artworkUri,
                sourceType = SourceType.LOCAL,
                dateAdded = timestamp,
                trackNumber = trackNumber,
                fileSizeBytes = fileSizeBytes,
                bitrateKbps = bitrateKbps,
                audioFormat = com.vibra.shared.ai.analysis.MetadataNormalizer.detectAudioFormat(rawFormat, file.absolutePath, null),
                lastModifiedMs = lastModifiedMs,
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
