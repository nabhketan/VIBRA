package com.vibra.shared.lyrics

import com.vibra.db.VibraDatabase
import com.vibra.shared.data.DatabaseDriverFactory
import com.vibra.shared.domain.model.LyricsFormat
import com.vibra.shared.platform.PlatformActions
import io.ktor.client.HttpClient
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LyricsPersistenceAndSearchTest {

    private fun insertSong(db: VibraDatabase, id: String, title: String, path: String) {
        db.vibraDatabaseQueries.upsertSong(
            id = id,
            title = title,
            artistId = null,
            artistName = "Test Artist",
            albumId = null,
            albumTitle = "Test Album",
            durationMs = 180_000L,
            genre = "Pop",
            year = 2024L,
            filePath = path,
            normalizedPath = path.lowercase(),
            artworkUri = null,
            sourceType = "LOCAL",
            streamUrl = null,
            mimeType = "audio/mpeg",
            dateAdded = 1000L,
            playCount = 0L,
            lastPlayedAt = null,
            trackNumber = null,
            fileSizeBytes = 1024L,
            bitrateKbps = 320L,
            audioFormat = "MP3",
            fileFingerprint = "fp_$id",
            lastModifiedMs = 1000L,
            isAvailable = 1L,
            normalizedTitle = title.lowercase(),
            normalizedArtist = "test artist",
            normalizedAlbum = "test album",
            metadataQuality = 1.0,
            albumArtist = null,
            discNumber = null,
            composer = null
        )
    }

    @Test
    fun persistsSyncedLrcAcrossRestartAndIsolatesDuplicateTitles() {
        runBlocking {
        val tempDir = Files.createTempDirectory("vibra_lrc_test").toFile()
        val dbFile = File(tempDir, "vibra.db")
        val actions = PlatformActions()
        val http = HttpClient()

        try {
            val driver1 = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
            val db1 = VibraDatabase(driver1)
            val repo1 = LyricsRepositoryImpl(db1, http)

            insertSong(db1, "song_a", "Same Title", "/music/a.mp3")
            insertSong(db1, "song_b", "Same Title", "/music/b.mp3")

            val lrcA = LrcParser.buildLrcContent(
                listOf(
                    LrcEditorLine(1, "Alpha one", 12_000L),
                    LrcEditorLine(2, "Alpha two", 15_500L)
                ),
                title = "Same Title",
                artist = "Test Artist"
            )
            val lrcB = LrcParser.buildLrcContent(
                listOf(
                    LrcEditorLine(1, "Beta one", 8_000L),
                    LrcEditorLine(2, "Beta two", 11_250L)
                ),
                title = "Same Title",
                artist = "Test Artist"
            )

            val fileA = actions.saveLrcFile("song_a", lrcA).getOrThrow()
            val fileB = actions.saveLrcFile("song_b", lrcB).getOrThrow()
            assertNotEquals(fileA, fileB)
            assertTrue(File(fileA).exists())
            assertTrue(File(fileB).exists())

            val saveResA = repo1.saveSyncedLrc("song_a", lrcA, filePath = fileA)
            val saveResB = repo1.saveSyncedLrc("song_b", lrcB, filePath = fileB)
            assertTrue(saveResA.isSuccess)
            assertTrue(saveResB.isSuccess)
            driver1.close()

            // Simulate app restart by reopening the same SQLite database file
            val driver2 = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
            val db2 = VibraDatabase(driver2)
            val repo2 = LyricsRepositoryImpl(db2, http)

            val loadedA = repo2.getLyricsForSong("song_a")
            val loadedB = repo2.getLyricsForSong("song_b")
            assertNotNull(loadedA)
            assertNotNull(loadedB)
            assertEquals(LyricsFormat.LRC, loadedA.format)
            assertEquals("SYNCED", loadedA.syncStatus)
            assertEquals(fileA, loadedA.filePath)
            assertEquals("Alpha one", loadedA.lines[0].text)
            assertEquals(12_000L, loadedA.lines[0].timestampMs)
            assertEquals("Beta one", loadedB.lines[0].text)
            assertEquals(8_000L, loadedB.lines[0].timestampMs)

            // Updating song_a must not touch song_b
            val updatedA = LrcParser.buildLrcContent(
                listOf(LrcEditorLine(1, "Alpha updated", 9_500L))
            )
            assertTrue(repo2.saveSyncedLrc("song_a", updatedA, filePath = fileA).isSuccess)
            assertEquals("Alpha updated", repo2.getLyricsForSong("song_a")?.lines?.firstOrNull()?.text)
            assertEquals("Beta one", repo2.getLyricsForSong("song_b")?.lines?.firstOrNull()?.text)

            driver2.close()
            File(fileA).delete()
            File(fileB).delete()
        } finally {
            http.close()
            tempDir.deleteRecursively()
        }
        }
    }
}
