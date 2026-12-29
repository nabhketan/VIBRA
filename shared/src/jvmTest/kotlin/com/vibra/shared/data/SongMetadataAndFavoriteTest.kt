package com.vibra.shared.data

import com.vibra.db.VibraDatabase
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SongMetadataAndFavoriteTest {

    @Test
    fun favoriteToggleAndMetadataEditsPersistAcrossRestartWithoutDuplicates() {
        runBlocking {
            val tempDir = Files.createTempDirectory("vibra_meta_fav_test").toFile()
            val dbFile = File(tempDir, "vibra.db")
            try {
                val driver1 = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
                val db1 = VibraDatabase(driver1)
                val musicRepo1 = MusicRepositoryImpl(db1)
                val playlistRepo1 = PlaylistRepositoryImpl(db1)

                val original = Song(
                    id = "s_meta_1",
                    title = "Initial Track",
                    artistName = "Unknown Artist",
                    albumTitle = "Unknown Album",
                    durationMs = 240_000L,
                    filePath = "/music/initial.mp3",
                    normalizedPath = "/music/initial.mp3",
                    dateAdded = 1000L
                )
                musicRepo1.upsertSongs(listOf(original))
                musicRepo1.recordPlayback("s_meta_1", 120_000L)
                val pl = playlistRepo1.createPlaylist("Mix")
                playlistRepo1.addTrackToPlaylist(pl.id, "s_meta_1")

                // Toggle favorite ON -> reflected everywhere without duplicates
                assertTrue(musicRepo1.toggleFavorite("s_meta_1"))
                assertEquals(1, musicRepo1.observeFavorites().first().size)
                assertTrue(musicRepo1.observeAllSongs().first().single().isFavorite)
                assertTrue(playlistRepo1.observePlaylistTracks(pl.id).first().single().isFavorite)

                // Toggle favorite OFF -> removed everywhere
                assertFalse(musicRepo1.toggleFavorite("s_meta_1"))
                assertEquals(0, musicRepo1.observeFavorites().first().size)
                assertFalse(musicRepo1.observeAllSongs().first().single().isFavorite)
                assertFalse(playlistRepo1.observePlaylistTracks(pl.id).first().single().isFavorite)

                // Toggle favorite ON again and edit all metadata fields + cover artwork
                assertTrue(musicRepo1.toggleFavorite("s_meta_1"))
                assertTrue(
                    musicRepo1.updateSongMetadata(
                        songId = "s_meta_1",
                        title = "",
                        artistName = "Bad",
                        albumTitle = "Bad"
                    ).isFailure
                )

                val updateRes = musicRepo1.updateSongMetadata(
                    songId = "s_meta_1",
                    title = "Edited Symphony",
                    artistName = "Composer A",
                    albumTitle = "Masterworks",
                    albumArtist = "Orchestra X",
                    genre = "Classical",
                    year = 2025,
                    trackNumber = 3,
                    discNumber = 2,
                    composer = "Maestro B",
                    artworkUri = "file:///artwork/cover_test.jpg"
                )
                assertTrue(updateRes.isSuccess)
                driver1.close()

                // Simulate app restart by reopening the same SQLite database
                val driver2 = DatabaseDriverFactory.createOrMigrateDriver(dbFile)
                val db2 = VibraDatabase(driver2)
                val musicRepo2 = MusicRepositoryImpl(db2)
                val playlistRepo2 = PlaylistRepositoryImpl(db2)

                val favs = musicRepo2.observeFavorites().first()
                assertEquals(1, favs.size)

                val reloaded = musicRepo2.getSongById("s_meta_1")
                assertNotNull(reloaded)
                assertTrue(reloaded.isFavorite)
                assertEquals(1L, reloaded.playCount)
                assertEquals("/music/initial.mp3", reloaded.filePath)
                assertEquals("Edited Symphony", reloaded.title)
                assertEquals("Composer A", reloaded.artistName)
                assertEquals("Masterworks", reloaded.albumTitle)
                assertEquals("Orchestra X", reloaded.albumArtist)
                assertEquals("Classical", reloaded.genre)
                assertEquals(2025, reloaded.year)
                assertEquals(3, reloaded.trackNumber)
                assertEquals(2, reloaded.discNumber)
                assertEquals("Maestro B", reloaded.composer)
                assertEquals("file:///artwork/cover_test.jpg", reloaded.artworkUri)

                val plTrack = playlistRepo2.observePlaylistTracks(pl.id).first().single()
                assertTrue(plTrack.isFavorite)
                assertEquals("Edited Symphony", plTrack.title)
                assertEquals("Orchestra X", plTrack.albumArtist)
                assertEquals(2, plTrack.discNumber)
                assertEquals("Maestro B", plTrack.composer)
                assertEquals("file:///artwork/cover_test.jpg", plTrack.artworkUri)

                driver2.close()
            } finally {
                tempDir.deleteRecursively()
            }
        }
    }
}
