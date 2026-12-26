package com.vibra.shared.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.vibra.db.VibraDatabase
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MusicAndPlaylistRepositoryTest {

    private fun createInMemoryDb(): VibraDatabase {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        VibraDatabase.Schema.create(driver)
        return VibraDatabase(driver)
    }

    @Test
    fun deduplicatesByNormalizedPathAndPersistsFavoritesAndPlaylists() = runBlocking {
        val db = createInMemoryDb()
        val musicRepo = MusicRepositoryImpl(db)
        val playlistRepo = PlaylistRepositoryImpl(db)

        val song1 = Song(
            id = "s1",
            title = "Track One",
            artistName = "Artist A",
            albumTitle = "Album X",
            durationMs = 180_000L,
            filePath = "C:\\Music\\track1.mp3",
            normalizedPath = "c:\\music\\track1.mp3",
            sourceType = SourceType.LOCAL,
            dateAdded = 1000L
        )
        val song1Dup = song1.copy(id = "s1_dup", title = "Track One Updated")
        val song2 = song1.copy(
            id = "s2",
            title = "Track Two",
            filePath = "C:\\Music\\track2.mp3",
            normalizedPath = "c:\\music\\track2.mp3"
        )

        musicRepo.upsertSongs(listOf(song1, song2))
        musicRepo.upsertSongs(listOf(song1Dup))

        val all = musicRepo.observeAllSongs().first()
        assertEquals(2, all.size)

        assertTrue(musicRepo.toggleFavorite("s1"))
        assertEquals(1, musicRepo.observeFavorites().first().size)
        assertFalse(musicRepo.toggleFavorite("s1"))
        assertEquals(0, musicRepo.observeFavorites().first().size)

        val pl = playlistRepo.createPlaylist("Roadtrip", "Best tracks")
        playlistRepo.addTrackToPlaylist(pl.id, "s1")
        playlistRepo.addTrackToPlaylist(pl.id, "s2")
        assertEquals(listOf("s1", "s2"), playlistRepo.observePlaylistTracks(pl.id).first().map { it.id })

        playlistRepo.reorderPlaylistTracks(pl.id, listOf("s2", "s1"))
        assertEquals(listOf("s2", "s1"), playlistRepo.observePlaylistTracks(pl.id).first().map { it.id })
    }
}
