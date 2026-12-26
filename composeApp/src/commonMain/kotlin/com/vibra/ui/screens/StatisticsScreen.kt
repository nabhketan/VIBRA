package com.vibra.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.Song
import com.vibra.shared.stats.BucketStat
import com.vibra.shared.stats.ListeningStatsSummary
import com.vibra.shared.stats.RankedItem
import com.vibra.shared.stats.StatisticsRepository
import com.vibra.shared.stats.StatsTimeRange
import com.vibra.ui.components.DefaultVibraArtwork
import com.vibra.ui.components.GlassCard
import com.vibra.ui.components.MiniWaveformGraphic
import com.vibra.ui.components.SectionHeader
import com.vibra.ui.components.SongMoreMenuButton
import com.vibra.ui.components.VibraColors
import kotlinx.coroutines.launch

@Composable
fun StatisticsScreen(
    statisticsRepository: StatisticsRepository,
    allSongs: List<Song>,
    playlists: List<Playlist>,
    onPlaySong: (Song, List<Song>, Int) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (String, Song) -> Unit,
    onGoToAlbum: (String) -> Unit,
    onGoToArtist: (String) -> Unit,
    onShareSong: (Song) -> Unit,
    onOpenWithSong: (Song) -> Unit,
    onRemoveFromLibrary: (Song) -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedRange by remember { mutableStateOf(StatsTimeRange.DAYS_7) }
    val summary by statisticsRepository.observeStats(selectedRange).collectAsState(initial = ListeningStatsSummary())
    var minListenSec by remember { mutableStateOf(15) }
    var selectedGenre by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        minListenSec = statisticsRepository.getMinListenSeconds()
    }

    // Genre drill-down view
    if (selectedGenre != null) {
        val genreSongs = remember(selectedGenre, allSongs) {
            if (selectedGenre == "Unknown") {
                allSongs.filter { it.genre.isNullOrBlank() }
            } else {
                allSongs.filter { it.genre.equals(selectedGenre, ignoreCase = true) }
            }
        }
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { selectedGenre = null }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = VibraColors.TextPrimary)
                }
                Text("Genre: $selectedGenre (${genreSongs.size})", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(genreSongs, key = { _, s -> s.id }) { idx, song ->
                    GlassCard(onClick = { onPlaySong(song, genreSongs, idx) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DefaultVibraArtwork(song.artworkUri, song.title, 46.dp, 8.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(song.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${song.artistName} • ${song.albumTitle}", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, maxLines = 1)
                            }
                            SongMoreMenuButton(
                                song = song,
                                playlists = playlists,
                                onPlayNow = { onPlaySong(it, genreSongs, idx) },
                                onPlayNext = onPlayNext,
                                onAddToQueue = onAddToQueue,
                                onToggleFavorite = onToggleFavorite,
                                onAddToPlaylist = onAddToPlaylist,
                                onGoToAlbum = onGoToAlbum,
                                onGoToArtist = onGoToArtist,
                                onShare = onShareSong,
                                onOpenWith = onOpenWithSong,
                                onRemoveFromLibrary = onRemoveFromLibrary
                            )
                        }
                    }
                }
            }
        }
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 820.dp

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Column {
                    Text("Listening Stats & Insights", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Local analytics • ${summary.totalSessions} meaningful sessions",
                        style = MaterialTheme.typography.labelMedium,
                        color = VibraColors.TextSecondary
                    )
                }
            }

            // Listening Time (2/3 width) + Top Genres Donut (1/3 width)
            item {
                if (isWide) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(320.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        ListeningTimeCard(
                            summary = summary,
                            selectedRange = selectedRange,
                            onSelectRange = { selectedRange = it },
                            modifier = Modifier.weight(2f).fillMaxHeight()
                        )
                        TopGenresDonutCard(
                            genres = summary.topGenres,
                            onSelectGenre = { selectedGenre = it },
                            modifier = Modifier.weight(1f).fillMaxHeight()
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ListeningTimeCard(
                            summary = summary,
                            selectedRange = selectedRange,
                            onSelectRange = { selectedRange = it },
                            modifier = Modifier.fillMaxWidth()
                        )
                        TopGenresDonutCard(
                            genres = summary.topGenres,
                            onSelectGenre = { selectedGenre = it },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Top Played Songs (tapping plays it & queues the rest of the Top Played list!)
            item {
                val topPlayedSongObjects = remember(summary.topSongs, allSongs) {
                    summary.topSongs.mapNotNull { ranked -> allSongs.firstOrNull { it.id == ranked.songId } }
                }
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader(title = "Top Played Songs", actionText = "Play All", onActionClick = {
                            if (topPlayedSongObjects.isNotEmpty()) {
                                onPlaySong(topPlayedSongObjects.first(), topPlayedSongObjects, 0)
                            }
                        })
                        if (summary.topSongs.isEmpty()) {
                            Text("Play tracks for at least ${minListenSec}s to populate top played songs.", color = VibraColors.TextSecondary)
                        } else {
                            summary.topSongs.forEachIndexed { idx, item ->
                                val songObj = allSongs.firstOrNull { it.id == item.songId }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = songObj != null) {
                                            if (songObj != null) {
                                                val queueIdx = topPlayedSongObjects.indexOfFirst { it.id == songObj.id }.coerceAtLeast(0)
                                                onPlaySong(songObj, topPlayedSongObjects, queueIdx)
                                            }
                                        }
                                        .padding(vertical = 6.dp, horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "%02d".format(idx + 1),
                                        modifier = Modifier.width(34.dp),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = VibraColors.TextSecondary
                                    )
                                    DefaultVibraArtwork(songObj?.artworkUri, item.name, 40.dp, 8.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(item.subtitle, style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, maxLines = 1)
                                    }
                                    Text(
                                        formatListenDuration(item.totalDurationMs),
                                        modifier = Modifier.width(68.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = VibraColors.TextSecondary
                                    )
                                    MiniWaveformGraphic(active = idx == 0, modifier = Modifier.width(64.dp).height(18.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(VibraColors.NeonGradient)
                                            .padding(horizontal = 12.dp, vertical = 4.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text("${item.playCount}", color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                if (idx < summary.topSongs.lastIndex) {
                                    HorizontalDivider(color = VibraColors.Border.copy(alpha = 0.5f))
                                }
                            }
                        }
                    }
                }
            }

            // Offline vs Online + 30-day calendar + threshold
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Offline: ${formatListenDuration(summary.offlineListeningMs)}", color = VibraColors.GenreLofi, fontWeight = FontWeight.SemiBold)
                            Text("Online: ${formatListenDuration(summary.onlineListeningMs)}", color = VibraColors.GenreOther, fontWeight = FontWeight.SemiBold)
                        }
                        Text("30-Day Activity Calendar", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        val maxMs = (summary.daily30Activity.maxOfOrNull { it.durationMs } ?: 1L).coerceAtLeast(1L)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            summary.daily30Activity.forEach { day ->
                                val intensity = (day.durationMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(22.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(
                                            if (day.durationMs == 0L) VibraColors.CardActive
                                            else VibraColors.Accent.copy(alpha = 0.25f + intensity * 0.75f)
                                        )
                                )
                            }
                        }
                        HorizontalDivider(color = VibraColors.Border)
                        Text("Minimum Play Threshold: ${minListenSec}s", style = MaterialTheme.typography.bodyMedium)
                        Slider(
                            value = minListenSec.toFloat(),
                            onValueChange = { minListenSec = it.toInt() },
                            onValueChangeFinished = { scope.launch { statisticsRepository.setMinListenSeconds(minListenSec) } },
                            valueRange = 5f..60f
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ListeningTimeCard(
    summary: ListeningStatsSummary,
    selectedRange: StatsTimeRange,
    onSelectRange: (StatsTimeRange) -> Unit,
    modifier: Modifier = Modifier
) {
    var showRangeMenu by remember { mutableStateOf(false) }
    val avgDailyMs = (summary.rangeListeningMs / selectedRange.days.toLong().coerceAtLeast(1L))

    GlassCard(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("Listening Time", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text("${selectedRange.label} listening trends", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                }
                Box {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(VibraColors.CardActive)
                            .clickable { showRangeMenu = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(selectedRange.label, style = MaterialTheme.typography.labelMedium, color = VibraColors.TextPrimary)
                    }
                    DropdownMenu(expanded = showRangeMenu, onDismissRequest = { showRangeMenu = false }) {
                        StatsTimeRange.entries.forEach { range ->
                            DropdownMenuItem(
                                text = { Text(range.label) },
                                onClick = {
                                    onSelectRange(range)
                                    showRangeMenu = false
                                }
                            )
                        }
                    }
                }
            }

            Column {
                SmoothAreaLineChart(
                    buckets = summary.chartBuckets,
                    modifier = Modifier.fillMaxWidth().height(135.dp)
                )
                Spacer(Modifier.height(6.dp))
                val labelStep = (summary.chartBuckets.size / 7).coerceAtLeast(1)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    summary.chartBuckets.filterIndexed { idx, _ -> idx % labelStep == 0 || idx == summary.chartBuckets.lastIndex }
                        .take(8)
                        .forEach { b ->
                            Text(b.label, style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary)
                        }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${summary.topSongs.size}", style = MaterialTheme.typography.titleLarge, color = VibraColors.Accent, fontWeight = FontWeight.Bold)
                    Text("Total Songs", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${summary.topArtists.size}", style = MaterialTheme.typography.titleLarge, color = VibraColors.Accent, fontWeight = FontWeight.Bold)
                    Text("Artists", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(formatListenDuration(avgDailyMs), style = MaterialTheme.typography.titleLarge, color = VibraColors.Accent, fontWeight = FontWeight.Bold)
                    Text("Avg/Day", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun TopGenresDonutCard(
    genres: List<RankedItem>,
    onSelectGenre: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val genreColors = listOf(
        VibraColors.GenreElectronic,
        VibraColors.GenreIndie,
        VibraColors.GenreLofi,
        VibraColors.GenreAmbient,
        VibraColors.GenreOther
    )

    GlassCard(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxSize().padding(18.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Top Genres", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Box(modifier = Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.size(145.dp)) {
                    val total = genres.sumOf { it.totalDurationMs }.coerceAtLeast(1L).toFloat()
                    var startAngle = -90f
                    val strokeW = 24f
                    if (genres.isEmpty()) {
                        drawArc(
                            color = Color(0xFF2B3744),
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = strokeW, cap = StrokeCap.Round)
                        )
                    } else {
                        genres.take(5).forEachIndexed { idx, item ->
                            val sweep = ((item.totalDurationMs / total) * 360f).coerceAtLeast(18f)
                            drawArc(
                                color = genreColors[idx % genreColors.size],
                                startAngle = startAngle,
                                sweepAngle = (sweep - 6f).coerceAtLeast(8f),
                                useCenter = false,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                            startAngle += sweep
                        }
                    }
                    drawArc(
                        color = VibraColors.GenreIndie.copy(alpha = 0.45f),
                        startAngle = 0f,
                        sweepAngle = 260f,
                        useCenter = false,
                        topLeft = Offset(26f, 26f),
                        size = Size(size.width - 52f, size.height - 52f),
                        style = Stroke(width = 12f, cap = StrokeCap.Round)
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (genres.isEmpty()) {
                    Text("No genre activity recorded yet", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                } else {
                    genres.take(5).forEachIndexed { idx, item ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.clickable { onSelectGenre(item.name) }
                        ) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(genreColors[idx % genreColors.size]))
                            Text(item.name, style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SmoothAreaLineChart(buckets: List<BucketStat>, modifier: Modifier = Modifier) {
    val borderColor = VibraColors.Border
    val accentColor = VibraColors.Accent
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        for (g in 1..3) {
            val y = h * g / 4f
            drawLine(color = borderColor.copy(alpha = 0.5f), start = Offset(0f, y), end = Offset(w, y), strokeWidth = 1f)
        }
        if (buckets.size < 2) return@Canvas
        val maxVal = (buckets.maxOfOrNull { it.durationMs } ?: 1L).coerceAtLeast(1L).toFloat()
        val stepX = w / (buckets.size - 1)
        val points = buckets.mapIndexed { idx, b ->
            Offset(idx * stepX, h - (b.durationMs / maxVal) * h * 0.78f - 14f)
        }

        val linePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 0 until points.lastIndex) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val cx = (p0.x + p1.x) / 2f
                cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
            }
        }
        val areaPath = Path().apply {
            addPath(linePath)
            lineTo(points.last().x, h)
            lineTo(points.first().x, h)
            close()
        }

        drawPath(
            path = areaPath,
            brush = Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.35f), Color.Transparent))
        )
        drawPath(
            path = linePath,
            brush = VibraColors.NeonGradient,
            style = Stroke(width = 4.5f, cap = StrokeCap.Round)
        )
        drawCircle(color = accentColor, radius = 6f, center = points.last())
    }
}

private fun formatListenDuration(ms: Long): String {
    val totalMinutes = ms / 60_000L
    val hours = totalMinutes / 60L
    val mins = totalMinutes % 60L
    return if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
}
