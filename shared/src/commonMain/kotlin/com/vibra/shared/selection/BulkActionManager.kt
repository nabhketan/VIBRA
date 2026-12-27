package com.vibra.shared.selection

import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.interfaces.PlaylistRepository
import com.vibra.shared.domain.model.Song
import com.vibra.shared.platform.PlatformActions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex

data class BulkActionResult(
    val actionName: String,
    val successCount: Int = 0,
    val skippedCount: Int = 0,
    val failedItems: List<Pair<String, String>> = emptyList(),
    val createdPlaylistId: String? = null,
    val createdPlaylistName: String? = null,
    val message: String
) {
    val hasFailures: Boolean get() = failedItems.isNotEmpty()
}

class BulkActionManager(
    private val selectionManager: SelectionManager,
    private val musicRepository: MusicRepository,
    private val playlistRepository: PlaylistRepository,
    private val fileDeleter: (Song) -> Result<Boolean>
) {
    constructor(
        selectionManager: SelectionManager,
        musicRepository: MusicRepository,
        playlistRepository: PlaylistRepository,
        platformActions: PlatformActions
    ) : this(
        selectionManager = selectionManager,
        musicRepository = musicRepository,
        playlistRepository = playlistRepository,
        fileDeleter = { song -> platformActions.deleteSongFile(song) }
    )

    private val executionMutex = Mutex()
    private val _isExecuting = MutableStateFlow(false)
    val isExecuting: StateFlow<Boolean> = _isExecuting.asStateFlow()

    private fun resolveSelectedSongs(availableSongs: List<Song>): List<Song> {
        val byId = availableSongs.associateBy { it.id }
        return selectionManager.selectedTrackIds.mapNotNull { byId[it] }
    }

    suspend fun deleteSelectedSongs(availableSongs: List<Song>): BulkActionResult {
        if (!executionMutex.tryLock()) {
            return BulkActionResult("Delete", message = "Another bulk action is already in progress.")
        }
        _isExecuting.value = true
        try {
            val targets = resolveSelectedSongs(availableSongs)
            if (targets.isEmpty()) {
                return BulkActionResult("Delete", message = "No songs selected.")
            }

            var deletedCount = 0
            val failures = mutableListOf<Pair<String, String>>()

            for (song in targets) {
                val fileResult = fileDeleter(song)
                if (fileResult.isSuccess) {
                    runCatching { musicRepository.deleteSong(song.id) }
                        .onSuccess { deletedCount++ }
                        .onFailure { err -> failures += song.title to (err.message ?: "Database update failed") }
                } else {
                    failures += song.title to (fileResult.exceptionOrNull()?.message ?: "Could not delete file")
                }
            }

            selectionManager.exitSelectionMode()

            val msg = buildString {
                append("Deleted $deletedCount song${if (deletedCount == 1) "" else "s"}")
                if (failures.isNotEmpty()) {
                    append(". ${failures.size} failed (kept in library)")
                }
                append(".")
            }
            return BulkActionResult(
                actionName = "Delete",
                successCount = deletedCount,
                failedItems = failures,
                message = msg
            )
        } finally {
            _isExecuting.value = false
            executionMutex.unlock()
        }
    }

    suspend fun removeSelectedFromLibrary(availableSongs: List<Song>): BulkActionResult {
        if (!executionMutex.tryLock()) {
            return BulkActionResult("Remove from Library", message = "Another bulk action is already in progress.")
        }
        _isExecuting.value = true
        try {
            val targets = resolveSelectedSongs(availableSongs)
            if (targets.isEmpty()) {
                return BulkActionResult("Remove from Library", message = "No songs selected.")
            }

            var removedCount = 0
            val failures = mutableListOf<Pair<String, String>>()

            for (song in targets) {
                runCatching { musicRepository.deleteSong(song.id) }
                    .onSuccess { removedCount++ }
                    .onFailure { err -> failures += song.title to (err.message ?: "Failed to remove") }
            }

            selectionManager.exitSelectionMode()

            val msg = buildString {
                append("Removed $removedCount song${if (removedCount == 1) "" else "s"} from library (original files untouched)")
                if (failures.isNotEmpty()) append(". ${failures.size} failed")
                append(".")
            }
            return BulkActionResult(
                actionName = "Remove from Library",
                successCount = removedCount,
                failedItems = failures,
                message = msg
            )
        } finally {
            _isExecuting.value = false
            executionMutex.unlock()
        }
    }

    suspend fun addSelectedToPlaylist(playlistId: String, availableSongs: List<Song>): BulkActionResult {
        if (!executionMutex.tryLock()) {
            return BulkActionResult("Add to Playlist", message = "Another bulk action is already in progress.")
        }
        _isExecuting.value = true
        try {
            val targets = resolveSelectedSongs(availableSongs)
            if (targets.isEmpty()) {
                return BulkActionResult("Add to Playlist", message = "No songs selected.")
            }
            val playlist = playlistRepository.observeAllPlaylists().first().firstOrNull { it.id == playlistId }
                ?: return BulkActionResult("Add to Playlist", failedItems = listOf("Playlist" to "Playlist not found"), message = "Destination playlist no longer exists.")

            val existingTracks = playlistRepository.observePlaylistTracks(playlistId).first()
            val existingIds = existingTracks.map { it.id }.toMutableSet()
            val existingPaths = existingTracks.map { it.normalizedPath }.toMutableSet()

            var addedCount = 0
            var alreadyPresent = 0
            val failures = mutableListOf<Pair<String, String>>()

            for (song in targets) {
                if (song.id in existingIds || song.normalizedPath in existingPaths) {
                    alreadyPresent++
                    continue
                }
                runCatching { playlistRepository.addTrackToPlaylist(playlistId, song.id) }
                    .onSuccess {
                        existingIds += song.id
                        existingPaths += song.normalizedPath
                        addedCount++
                    }
                    .onFailure { err -> failures += song.title to (err.message ?: "Failed to add") }
            }

            selectionManager.exitSelectionMode()

            val msg = buildString {
                append("Added $addedCount song${if (addedCount == 1) "" else "s"} to \"${playlist.name}\"")
                if (alreadyPresent > 0) append(" ($alreadyPresent already present)")
                if (failures.isNotEmpty()) append(", ${failures.size} failed")
                append(".")
            }
            return BulkActionResult(
                actionName = "Add to Playlist",
                successCount = addedCount,
                skippedCount = alreadyPresent,
                failedItems = failures,
                message = msg
            )
        } finally {
            _isExecuting.value = false
            executionMutex.unlock()
        }
    }

    suspend fun createPlaylistFromSelection(
        name: String,
        description: String = "",
        artworkUri: String? = null,
        availableSongs: List<Song>
    ): BulkActionResult {
        if (!executionMutex.tryLock()) {
            return BulkActionResult("Create Playlist", message = "Another bulk action is already in progress.")
        }
        _isExecuting.value = true
        try {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) {
                return BulkActionResult("Create Playlist", failedItems = listOf("Name" to "Playlist name cannot be empty"), message = "Please enter a playlist name.")
            }

            val existing = playlistRepository.observeAllPlaylists().first()
            if (existing.any { it.name.equals(trimmed, ignoreCase = true) }) {
                return BulkActionResult(
                    "Create Playlist",
                    failedItems = listOf("Name" to "A playlist named \"$trimmed\" already exists"),
                    message = "A playlist named \"$trimmed\" already exists."
                )
            }

            val targets = resolveSelectedSongs(availableSongs)
            if (targets.isEmpty()) {
                return BulkActionResult("Create Playlist", message = "No songs selected.")
            }

            val chosenArtwork = artworkUri ?: targets.firstNotNullOfOrNull { it.artworkUri }
            val created = playlistRepository.createPlaylist(
                name = trimmed,
                description = description.trim(),
                artworkUri = chosenArtwork
            )

            var addedCount = 0
            val seenIds = mutableSetOf<String>()
            val seenPaths = mutableSetOf<String>()
            val failures = mutableListOf<Pair<String, String>>()
            for (song in targets) {
                if (!seenIds.add(song.id) || !seenPaths.add(song.normalizedPath)) continue
                runCatching { playlistRepository.addTrackToPlaylist(created.id, song.id) }
                    .onSuccess { addedCount++ }
                    .onFailure { err -> failures += song.title to (err.message ?: "Failed to add") }
            }

            selectionManager.exitSelectionMode()

            val msg = buildString {
                append("Created \"${created.name}\" with $addedCount song${if (addedCount == 1) "" else "s"}")
                if (failures.isNotEmpty()) append(" (${failures.size} failed)")
                append(".")
            }
            return BulkActionResult(
                actionName = "Create Playlist",
                successCount = addedCount,
                failedItems = failures,
                createdPlaylistId = created.id,
                createdPlaylistName = created.name,
                message = msg
            )
        } finally {
            _isExecuting.value = false
            executionMutex.unlock()
        }
    }
}
