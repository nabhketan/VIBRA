package com.vibra.shared.ai

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.vibra.db.VibraDatabase
import com.vibra.shared.ai.analysis.MetadataAnalysisEngine
import com.vibra.shared.ai.models.AnalysisStage
import com.vibra.shared.ai.models.AnalysisStatus
import com.vibra.shared.ai.models.DuplicateMatchType
import com.vibra.shared.ai.repository.AiMetadataRepository
import com.vibra.shared.data.DatabaseDriverFactory
import com.vibra.shared.data.MusicRepositoryImpl
import com.vibra.shared.data.ThemeRepositoryImpl
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import com.vibra.shared.scanner.WindowsMediaScanner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class Stage1MetadataIntegrationTest {

    @Test
    fun migratesLegacyV1DatabasePreservingExistingDataAndEnforcingForeignKeys() {
        val tempDir = Files.createTempDirectory("vibra_mig_test").toFile()
        val dbFile = File(tempDir, "vibra.db")
        try {
            // Create a legacy v1 database with user_version == 0 (matching pre-AI Windows builds)
            val v1Driver = JdbcSqliteDriver("jdbc:sqlite:${dbFile.absolutePath}")
            val v1Statements = listOf(
                "CREATE TABLE Artist (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, artworkUri TEXT);",
                "CREATE TABLE Album (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, artistId TEXT REFERENCES Artist(id) ON DELETE SET NULL, year INTEGER, artworkUri TEXT);",
                "CREATE TABLE Song (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, artistId TEXT REFERENCES Artist(id) ON DELETE SET NULL, artistName TEXT NOT NULL, albumId TEXT REFERENCES Album(id) ON DELETE SET NULL, albumTitle TEXT NOT NULL, durationMs INTEGER NOT NULL, genre TEXT, year INTEGER, filePath TEXT NOT NULL, normalizedPath TEXT NOT NULL UNIQUE, artworkUri TEXT, sourceType TEXT NOT NULL DEFAULT 'LOCAL', streamUrl TEXT, mimeType TEXT, dateAdded INTEGER NOT NULL, playCount INTEGER NOT NULL DEFAULT 0, lastPlayedAt INTEGER);",
                "CREATE TABLE Playlist (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, description TEXT NOT NULL DEFAULT '', artworkUri TEXT, isSmart INTEGER NOT NULL DEFAULT 0, smartRuleJson TEXT, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL);",
                "CREATE TABLE PlaylistTrack (id TEXT NOT NULL PRIMARY KEY, playlistId TEXT NOT NULL REFERENCES Playlist(id) ON DELETE CASCADE, songId TEXT NOT NULL REFERENCES Song(id) ON DELETE CASCADE, position INTEGER NOT NULL, addedAt INTEGER NOT NULL);",
                "CREATE TABLE PlaybackHistory (id TEXT NOT NULL PRIMARY KEY, songId TEXT NOT NULL REFERENCES Song(id) ON DELETE CASCADE, playedAt INTEGER NOT NULL, durationPlayedMs INTEGER NOT NULL DEFAULT 0);",
                "CREATE TABLE Favorite (songId TEXT NOT NULL PRIMARY KEY REFERENCES Song(id) ON DELETE CASCADE, addedAt INTEGER NOT NULL);",
                "CREATE TABLE Lyrics (id TEXT NOT NULL PRIMARY KEY, songId TEXT NOT NULL UNIQUE REFERENCES Song(id) ON DELETE CASCADE, format TEXT NOT NULL DEFAULT 'PLAIN', content TEXT NOT NULL, source TEXT NOT NULL DEFAULT 'MANUAL', updatedAt INTEGER NOT NULL);",
                "CREATE TABLE SavedStream (id TEXT NOT NULL PRIMARY KEY, sourceUrl TEXT NOT NULL UNIQUE, title TEXT NOT NULL, artist TEXT NOT NULL DEFAULT 'Unknown Artist', artworkUrl TEXT, durationMs INTEGER, providerName TEXT NOT NULL DEFAULT 'Direct URL', lastValidationStatus TEXT NOT NULL DEFAULT 'VALID', lastValidatedAt INTEGER NOT NULL, mimeType TEXT);",
                "CREATE TABLE ThemePreset (id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, mode TEXT NOT NULL, accentColorHex TEXT NOT NULL, backgroundHex TEXT NOT NULL, transparency REAL NOT NULL DEFAULT 1.0, blurRadius REAL NOT NULL DEFAULT 0.0, cornerRadius REAL NOT NULL DEFAULT 16.0, artworkSize REAL NOT NULL DEFAULT 1.0, fontScale REAL NOT NULL DEFAULT 1.0, animationsEnabled INTEGER NOT NULL DEFAULT 1, isCustom INTEGER NOT NULL DEFAULT 0);",
                "CREATE TABLE UserSettings (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL);",
                "INSERT INTO Artist VALUES ('a1', 'Legacy Artist', NULL);",
                "INSERT INTO Album VALUES ('al1', 'Legacy Album', 'a1', 2021, NULL);",
                "INSERT INTO Song VALUES ('s1', 'Legacy Track', 'a1', 'Legacy Artist', 'al1', 'Legacy Album', 180000, 'Indie', 2021, 'C:\\Music\\legacy.mp3', 'c:\\music\\legacy.mp3', NULL, 'LOCAL', NULL, 'audio/mpeg', 1000, 7, 2000);",
                "INSERT INTO Favorite VALUES ('s1', 2000);"
            )
            v1Statements.forEach { v1Driver.execute(null, it, 0) }
            v1Driver.close()

            // Reopen through new migration-aware factory
            val migratedDriver = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
            val db = VibraDatabase(migratedDriver)
            val q = db.vibraDatabaseQueries

            // Existing v1 data survived untouched
            val song = q.selectSongById("s1").executeAsOne()
            assertEquals("Legacy Track", song.title)
            assertEquals(7L, song.playCount)
            assertEquals(1L, song.isAvailable)
            assertTrue(q.isFavorite("s1").executeAsOne())

            // New AI tables exist and foreign key CASCADE works
            q.upsertAnalysisStatus("s1", "METADATA", "COMPLETED", "fp_test", 1000L, "1.0.0", 0L, null, 3000L)
            assertNotNull(q.selectAnalysisStatusForSongStage("s1", "METADATA").executeAsOneOrNull())
            q.deleteSongById("s1")
            assertEquals(null, q.selectAnalysisStatusForSongStage("s1", "METADATA").executeAsOneOrNull())

            migratedDriver.close()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun scansAnalyzesDeduplicatesIncrementallySkipsAndPersistsAcrossRestart() = runBlocking {
        val tempDir = Files.createTempDirectory("vibra_stage1_test").toFile()
        val musicDir = File(tempDir, "music").apply { mkdirs() }
        val dbFile = File(tempDir, "vibra.db")
        try {
            // Create two identical WAV files (different filenames) and one separate file
            val wavA = writeTinyWav(File(musicDir, "01 - Sunrise.wav"), freqHz = 440.0, durationSec = 0.2)
            val wavCopy = File(musicDir, "copy_track.wav").also { wavA.copyTo(it, overwrite = true) }
            val wavB = writeTinyWav(File(musicDir, "02 - Moonlight.wav"), freqHz = 220.0, durationSec = 0.2)

            // Session 1: scan, insert missing file, analyze, detect duplicates
            run {
                val driver = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
                val db = VibraDatabase(driver)
                val musicRepo = MusicRepositoryImpl(db)
                val themeRepo = ThemeRepositoryImpl(db)
                val aiRepo = AiMetadataRepository(db)
                val scanner = WindowsMediaScanner(musicRepo, themeRepo)
                val engine = MetadataAnalysisEngine(musicRepo, aiRepo, WindowsMetadataReader(), themeRepo, maxConcurrency = 2)

                val scanned = scanner.scanFolder(musicDir.absolutePath)
                assertEquals(3, scanned.size)

                // Add a song pointing to a non-existent file to verify UNAVAILABLE handling
                musicRepo.upsertSongs(
                    listOf(
                        Song(
                            id = "missing_1",
                            title = "Deleted Track",
                            artistName = "Ghost",
                            albumTitle = "None",
                            durationMs = 120_000L,
                            filePath = File(musicDir, "does_not_exist.mp3").absolutePath,
                            normalizedPath = File(musicDir, "does_not_exist.mp3").absolutePath.lowercase(),
                            sourceType = SourceType.LOCAL,
                            dateAdded = 5000L
                        )
                    )
                )

                val run1 = engine.analyzeLibrary(AnalysisStage.METADATA)
                assertEquals(4, run1.totalCount)
                assertEquals(3, run1.completedCount)
                assertEquals(1, run1.unavailableCount)
                assertEquals(0, run1.failedCount)

                // Second run skips the 3 unchanged completed files
                val run2 = engine.analyzeLibrary(AnalysisStage.METADATA)
                assertEquals(3, run2.skippedCount)
                assertEquals(1, run2.unavailableCount)

                // Duplicate detector finds wavA and wavCopy as EXACT_FINGERPRINT
                val dups = engine.detectDuplicates()
                val exact = dups.filter { it.matchType == DuplicateMatchType.EXACT_FINGERPRINT }
                assertEquals(1, exact.size)
                assertEquals(2, exact.first().songs.size)

                driver.close()
            }

            // Session 2: reopen DB from disk (simulated app restart) and verify persistence
            run {
                val driver = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
                val db = VibraDatabase(driver)
                val musicRepo = MusicRepositoryImpl(db)
                val aiRepo = AiMetadataRepository(db)

                val songs = musicRepo.observeAllSongs().first()
                assertEquals(4, songs.size)

                val sunrise = songs.first { it.filePath == wavA.absolutePath }
                val copy = songs.first { it.filePath == wavCopy.absolutePath }
                val moonlight = songs.first { it.filePath == wavB.absolutePath }
                val deleted = songs.first { it.id == "missing_1" }

                assertEquals("Sunrise", sunrise.title)
                assertEquals("WAV", sunrise.audioFormat)
                assertNotNull(sunrise.fileFingerprint)
                assertEquals(sunrise.fileFingerprint, copy.fileFingerprint)
                assertTrue(sunrise.fileFingerprint != moonlight.fileFingerprint)
                assertTrue(sunrise.isAvailable)
                assertFalse(deleted.isAvailable)

                assertEquals(
                    AnalysisStatus.COMPLETED,
                    aiRepo.getAnalysisState(sunrise.id, AnalysisStage.METADATA)?.status
                )
                assertEquals(
                    AnalysisStatus.UNAVAILABLE,
                    aiRepo.getAnalysisState("missing_1", AnalysisStage.METADATA)?.status
                )
                assertTrue(aiRepo.getRegisteredModels().any { it.id == "vibra-metadata-v1" })

                driver.close()
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun writeTinyWav(file: File, freqHz: Double, durationSec: Double): File {
        val sampleRate = 8000
        val numSamples = (sampleRate * durationSec).toInt()
        val dataSize = numSamples * 2
        val header = ByteArray(44)
        fun putAscii(offset: Int, s: String) = s.forEachIndexed { i, c -> header[offset + i] = c.code.toByte() }
        fun putIntLE(offset: Int, v: Int) {
            header[offset] = (v and 0xFF).toByte()
            header[offset + 1] = ((v ushr 8) and 0xFF).toByte()
            header[offset + 2] = ((v ushr 16) and 0xFF).toByte()
            header[offset + 3] = ((v ushr 24) and 0xFF).toByte()
        }
        fun putShortLE(offset: Int, v: Int) {
            header[offset] = (v and 0xFF).toByte()
            header[offset + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        putAscii(0, "RIFF"); putIntLE(4, 36 + dataSize); putAscii(8, "WAVE")
        putAscii(12, "fmt "); putIntLE(16, 16); putShortLE(20, 1); putShortLE(22, 1)
        putIntLE(24, sampleRate); putIntLE(28, sampleRate * 2); putShortLE(32, 2); putShortLE(34, 16)
        putAscii(36, "data"); putIntLE(40, dataSize)

        val pcm = ByteArray(dataSize)
        for (i in 0 until numSamples) {
            val s = (kotlin.math.sin(2.0 * kotlin.math.PI * freqHz * i / sampleRate) * 16000.0).toInt().toShort()
            pcm[i * 2] = (s.toInt() and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s.toInt() ushr 8) and 0xFF).toByte()
        }
        file.writeBytes(header + pcm)
        return file
    }
}
