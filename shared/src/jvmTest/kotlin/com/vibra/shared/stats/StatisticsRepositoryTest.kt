package com.vibra.shared.stats

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.vibra.db.VibraDatabase
import com.vibra.shared.data.MusicRepositoryImpl
import com.vibra.shared.data.ThemeRepositoryImpl
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StatisticsRepositoryTest {

    @Test
    fun aggregatesListeningDurationAndGenresAcrossRanges() = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        VibraDatabase.Schema.create(driver)
        val db = VibraDatabase(driver)
        val musicRepo = MusicRepositoryImpl(db)
        val themeRepo = ThemeRepositoryImpl(db)
        val statsRepo = StatisticsRepository(db, themeRepo)

        val localSong = Song(
            id = "loc1",
            title = "Local Beat",
            artistName = "DJ Local",
            albumTitle = "Offline Album",
            durationMs = 200_000L,
            genre = "Electronic",
            filePath = "C:\\Music\\beat.mp3",
            normalizedPath = "c:\\music\\beat.mp3",
            sourceType = SourceType.LOCAL,
            dateAdded = 1000L
        )
        val onlineSong = localSong.copy(
            id = "onl1",
            title = "Stream Tune",
            artistName = "Net Artist",
            genre = null,
            filePath = "https://example.com/tune.mp3",
            normalizedPath = "https://example.com/tune.mp3",
            sourceType = SourceType.ONLINE_URL
        )

        musicRepo.upsertSongs(listOf(localSong, onlineSong))

        val h1 = statsRepo.recordNewSession("loc1", 45_000L)
        statsRepo.updateSessionDuration(h1, 60_000L)
        statsRepo.recordNewSession("onl1", 30_000L)

        val summary7d = statsRepo.observeStats(StatsTimeRange.DAYS_7).first()
        assertEquals(90_000L, summary7d.totalListeningMs)
        assertEquals(60_000L, summary7d.offlineListeningMs)
        assertEquals(30_000L, summary7d.onlineListeningMs)
        assertEquals(2, summary7d.totalSessions)
        assertTrue(summary7d.topGenres.any { it.name == "Electronic" })
        assertTrue(summary7d.topGenres.any { it.name == "Unknown" })

        val summary1y = statsRepo.observeStats(StatsTimeRange.YEAR_1).first()
        assertEquals(90_000L, summary1y.totalListeningMs)
        assertEquals(12, summary1y.chartBuckets.size)
    }
}
