package com.vibra.shared.selection

import com.vibra.db.VibraDatabase
import com.vibra.shared.data.DatabaseDriverFactory
import com.vibra.shared.data.MusicRepositoryImpl
import com.vibra.shared.data.PlaylistRepositoryImpl
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SelectionAndBulkActionTest {

    @Test
    fun selectionManagerHandlesEnterToggleSelectAllDeselectPruneAndExit() {
        val mgr = SelectionManager()
        assertFalse(mgr.state.value.isSelectionMode)

        mgr.enterSelectionMode("s1")
        assertTrue(mgr.state.value.isSelectionMode)
        assertEquals(setOf("s1"), mgr.selectedTrackIds)

        mgr.toggleSelection("s2")
        assertEquals(listOf("s1", "s2"), mgr.selectedTrackIds.toList())

        mgr.toggleSelection("s1")
        assertEquals(setOf("s2"), mgr.selectedTrackIds)

        // Deselecting last item auto-exits selection mode
        mgr.toggleSelection("s2")
        assertFalse(mgr.state.value.isSelectionMode)
        assertTrue(mgr.selectedTrackIds.isEmpty())

        mgr.selectAll(listOf("s1", "s2", "s3"))
        assertEquals(3, mgr.state.value.selectedCount)

        mgr.deselectAll()
        assertTrue(mgr.state.value.isSelectionMode)
        assertEquals(0, mgr.state.value.selectedCount)

        mgr.selectAll(listOf("s1", "s2", "ghost"))
        mgr.pruneUnavailable(setOf("s1", "s2"))
        assertEquals(setOf("s1", "s2"), mgr.selectedTrackIds)

        mgr.exitSelectionMode()
        assertFalse(mgr.state.value.isSelectionMode)
        assertTrue(mgr.selectedTrackIds.isEmpty())
    }

    @Test
    fun bulkActionsHandleRemoveDeletePartialFailurePlaylistDedupCreateAndSameTitles() = runBlocking {
        val tempDir = Files.createTempDirectory("vibra_bulk_test").toFile()
        val dbFile = File(tempDir, "bulk.db")
        val f1 = File(tempDir, "a.mp3").apply { writeBytes(ByteArray(32) { 1 }) }
        val f2 = File(tempDir, "b.mp3").apply { writeBytes(ByteArray(32) { 2 }) }
        val f3 = File(tempDir, "c.mp3").apply { writeBytes(ByteArray(32) { 3 }) }
        val driver = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
        try {
            val db = VibraDatabase(driver)
            val musicRepo = MusicRepositoryImpl(db)
            val playlistRepo = PlaylistRepositoryImpl(db)
            val selection = SelectionManager()
            val bulk = BulkActionManager(
                selectionManager = selection,
                musicRepository = musicRepo,
                playlistRepository = playlistRepo,
                fileDeleter = { song ->
                    val f = File(song.filePath)
                    if (f.exists() && f.delete()) Result.success(true)
                    else Result.failure(IllegalStateException("File unavailable or protected: ${f.name}"))
                }
            )

            // Two tracks with IDENTICAL title ("Echo") but DIFFERENT file paths
            val s1 = Song("s1", "Echo", null, "Artist A", null, "Album 1", 180_000L, filePath = f1.absolutePath, normalizedPath = f1.absolutePath.lowercase(), artworkUri = "art_1", sourceType = SourceType.LOCAL, dateAdded = 100L)
            val s2 = Song("s2", "Echo", null, "Artist A", null, "Album 2", 180_000L, filePath = f2.absolutePath, normalizedPath = f2.absolutePath.lowercase(), artworkUri = "art_2", sourceType = SourceType.LOCAL, dateAdded = 200L)
            val s3 = Song("s3", "Track Three", null, "Artist B", null, "Album 3", 200_000L, filePath = f3.absolutePath, normalizedPath = f3.absolutePath.lowercase(), sourceType = SourceType.LOCAL, dateAdded = 300L)
            val sMissing = Song("s_miss", "Missing", null, "Ghost", null, "None", 100_000L, filePath = File(tempDir, "missing.mp3").absolutePath, normalizedPath = "missing.mp3", sourceType = SourceType.LOCAL, dateAdded = 400L)

            val all = listOf(s1, s2, s3, sMissing)
            musicRepo.upsertSongs(all)

            // 1. Add to existing playlist (pre-seed s1 to verify duplicate reporting)
            val existing = playlistRepo.createPlaylist("Mix One")
            playlistRepo.addTrackToPlaylist(existing.id, "s1")
            selection.selectAll(listOf("s1", "s2")) // s1 duplicate, s2 same title different path!
            val addRes = bulk.addSelectedToPlaylist(existing.id, all)
            assertEquals(1, addRes.successCount)
            assertEquals(1, addRes.skippedCount)
            assertEquals(listOf("s1", "s2"), playlistRepo.observePlaylistTracks(existing.id).first().map { it.id })

            // 2. Create new playlist preserving selection order (s2 then s1) + prevent duplicate name
            selection.enterSelectionMode("s2")
            selection.toggleSelection("s1")
            val dupNameRes = bulk.createPlaylistFromSelection("mix one", availableSongs = all)
            assertTrue(dupNameRes.hasFailures)

            val createRes = bulk.createPlaylistFromSelection("Roadtrip", "Custom", artworkUri = "art_2", availableSongs = all)
            assertNotNull(createRes.createdPlaylistId)
            assertEquals(2, createRes.successCount)
            assertEquals(listOf("s2", "s1"), playlistRepo.observePlaylistTracks(createRes.createdPlaylistId!!).first().map { it.id })
            val createdPl = playlistRepo.observeAllPlaylists().first().first { it.id == createRes.createdPlaylistId }
            assertEquals("art_2", createdPl.artworkUri)

            // 3. Remove from library does NOT delete physical file on disk
            selection.enterSelectionMode("s3")
            val remRes = bulk.removeSelectedFromLibrary(all)
            assertEquals(1, remRes.successCount)
            assertTrue(f3.exists(), "Remove from library must keep the original file untouched on disk")
            assertEquals(null, musicRepo.getSongById("s3"))

            // 4. Delete multiple with partial failure (s1 deletes cleanly, s_miss fails and stays in DB)
            val afterRemove = musicRepo.observeAllSongs().first()
            selection.enterSelectionMode("s1")
            selection.toggleSelection("s_miss")
            val delRes = bulk.deleteSelectedSongs(afterRemove)
            assertEquals(1, delRes.successCount)
            assertEquals(1, delRes.failedItems.size)
            assertFalse(f1.exists(), "Deleted file must be removed from disk")
            assertEquals(null, musicRepo.getSongById("s1"))
            assertNotNull(musicRepo.getSongById("s_miss"), "Failed deletion must remain in library")
            assertFalse(selection.state.value.isSelectionMode)
        } finally {
            driver.close()
            tempDir.deleteRecursively()
        }
    }
}
