package com.vibra.shared.stats

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import com.vibra.db.VibraDatabase
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.util.UUID

enum class StatsTimeRange(val label: String, val days: Int) {
    DAYS_7("Last 7 days", 7),
    DAYS_15("Last 15 days", 15),
    MONTH_1("Last month", 30),
    MONTHS_6("Last 6 months", 180),
    YEAR_1("Last year", 365)
}

data class RankedItem(
    val songId: String? = null,
    val name: String,
    val subtitle: String = "",
    val playCount: Long,
    val totalDurationMs: Long
)

data class BucketStat(
    val label: String,
    val durationMs: Long,
    val playCount: Int
)

data class ListeningStatsSummary(
    val totalListeningMs: Long = 0L,
    val rangeListeningMs: Long = 0L,
    val offlineListeningMs: Long = 0L,
    val onlineListeningMs: Long = 0L,
    val totalSessions: Int = 0,
    val topSongs: List<RankedItem> = emptyList(),
    val topArtists: List<RankedItem> = emptyList(),
    val topGenres: List<RankedItem> = emptyList(),
    val chartBuckets: List<BucketStat> = emptyList(),
    val daily30Activity: List<BucketStat> = emptyList()
)

class StatisticsRepository(
    private val db: VibraDatabase,
    private val themeRepository: ThemeRepository
) {
    private val queries = db.vibraDatabaseQueries

    fun observeStats(range: StatsTimeRange = StatsTimeRange.DAYS_7): Flow<ListeningStatsSummary> {
        return queries.selectAllPlaybackHistory()
            .asFlow()
            .mapToList(Dispatchers.Default)
            .map { rows ->
                val nowMs = Clock.System.now().toEpochMilliseconds()
                val dayMs = 86_400_000L
                val rangeCutoffMs = range.days.toLong() * dayMs
                val tz = TimeZone.currentSystemDefault()

                var totalMs = 0L
                var rangeMs = 0L
                var offlineMs = 0L
                var onlineMs = 0L

                val songMap = linkedMapOf<String, Triple<String, String, Pair<Long, Long>>>()
                val artistMap = linkedMapOf<String, Pair<Long, Long>>()
                val genreMap = linkedMapOf<String, Pair<Long, Long>>()
                val dayMap = linkedMapOf<Long, Pair<Long, Int>>()

                for (row in rows) {
                    val dur = row.durationPlayedMs.coerceAtLeast(0L)
                    totalMs += dur
                    val age = nowMs - row.playedAt
                    if (age <= rangeCutoffMs) {
                        rangeMs += dur
                    }
                    if (row.sourceType == SourceType.LOCAL.name) {
                        offlineMs += dur
                    } else {
                        onlineMs += dur
                    }

                    val existingSong = songMap[row.songId]
                    val sCount = (existingSong?.third?.first ?: 0L) + 1L
                    val sDur = (existingSong?.third?.second ?: 0L) + dur
                    songMap[row.songId] = Triple(row.title, row.artistName, sCount to sDur)

                    val aPrev = artistMap[row.artistName] ?: (0L to 0L)
                    artistMap[row.artistName] = (aPrev.first + 1L) to (aPrev.second + dur)

                    val genre = row.genre?.takeIf { it.isNotBlank() } ?: "Unknown"
                    val gPrev = genreMap[genre] ?: (0L to 0L)
                    genreMap[genre] = (gPrev.first + 1L) to (gPrev.second + dur)

                    val localDate = Instant.fromEpochMilliseconds(row.playedAt).toLocalDateTime(tz).date
                    val dayKey = localDate.toEpochDays().toLong()
                    val dPrev = dayMap[dayKey] ?: (0L to 0)
                    dayMap[dayKey] = (dPrev.first + dur) to (dPrev.second + 1)
                }

                val todayEpochDay = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(tz).date.toEpochDays().toLong()

                val daily30 = (29 downTo 0).map { offset ->
                    val dk = todayEpochDay - offset
                    val stat = dayMap[dk] ?: (0L to 0)
                    val date = LocalDate.fromEpochDays(dk.toInt())
                    BucketStat("${date.monthNumber}/${date.dayOfMonth}", stat.first, stat.second)
                }

                val chartBuckets: List<BucketStat> = when (range) {
                    StatsTimeRange.DAYS_7, StatsTimeRange.DAYS_15, StatsTimeRange.MONTH_1 -> {
                        val count = range.days
                        ((count - 1) downTo 0).map { offset ->
                            val dk = todayEpochDay - offset
                            val stat = dayMap[dk] ?: (0L to 0)
                            val date = LocalDate.fromEpochDays(dk.toInt())
                            BucketStat("${date.monthNumber}/${date.dayOfMonth}", stat.first, stat.second)
                        }
                    }
                    StatsTimeRange.MONTHS_6 -> {
                        // Group by 26 weeks
                        (25 downTo 0).map { weekOffset ->
                            var wDur = 0L
                            var wCount = 0
                            for (d in 0 until 7) {
                                val dk = todayEpochDay - (weekOffset * 7L + d)
                                val stat = dayMap[dk] ?: (0L to 0)
                                wDur += stat.first
                                wCount += stat.second
                            }
                            BucketStat("W${26 - weekOffset}", wDur, wCount)
                        }
                    }
                    StatsTimeRange.YEAR_1 -> {
                        // Group by 12 months (~30 days each)
                        (11 downTo 0).map { mOffset ->
                            var mDur = 0L
                            var mCount = 0
                            for (d in 0 until 30) {
                                val dk = todayEpochDay - (mOffset * 30L + d)
                                val stat = dayMap[dk] ?: (0L to 0)
                                mDur += stat.first
                                mCount += stat.second
                            }
                            BucketStat("M${12 - mOffset}", mDur, mCount)
                        }
                    }
                }

                ListeningStatsSummary(
                    totalListeningMs = totalMs,
                    rangeListeningMs = rangeMs,
                    offlineListeningMs = offlineMs,
                    onlineListeningMs = onlineMs,
                    totalSessions = rows.size,
                    topSongs = songMap.entries
                        .map { RankedItem(it.key, it.value.first, it.value.second, it.value.third.first, it.value.third.second) }
                        .sortedByDescending { it.playCount }
                        .take(10),
                    topArtists = artistMap.entries
                        .map { RankedItem(null, it.key, "", it.value.first, it.value.second) }
                        .sortedByDescending { it.playCount }
                        .take(10),
                    topGenres = genreMap.entries
                        .map { RankedItem(null, it.key, "", it.value.first, it.value.second) }
                        .sortedByDescending { it.totalDurationMs }
                        .take(8),
                    chartBuckets = chartBuckets,
                    daily30Activity = daily30
                )
            }
    }

    suspend fun recordNewSession(songId: String, durationPlayedMs: Long): String = withContext(Dispatchers.Default) {
        val now = Clock.System.now().toEpochMilliseconds()
        val id = UUID.randomUUID().toString()
        db.transaction {
            queries.incrementPlayCount(now, songId)
            queries.insertPlaybackHistory(id, songId, now, durationPlayedMs)
        }
        id
    }

    suspend fun updateSessionDuration(historyId: String, durationPlayedMs: Long) = withContext(Dispatchers.Default) {
        queries.updatePlaybackHistoryDuration(durationPlayedMs, historyId)
    }

    suspend fun getMinListenSeconds(): Int {
        return themeRepository.getSetting("min_listen_seconds")?.toIntOrNull() ?: 15
    }

    suspend fun setMinListenSeconds(seconds: Int) {
        themeRepository.setSetting("min_listen_seconds", seconds.coerceIn(5, 120).toString())
    }
}
