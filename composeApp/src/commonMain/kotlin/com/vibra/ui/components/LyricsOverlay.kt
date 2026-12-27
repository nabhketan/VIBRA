package com.vibra.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibra.shared.domain.interfaces.LyricsRepository
import com.vibra.shared.domain.model.LyricsFormat
import com.vibra.shared.domain.model.Song
import com.vibra.shared.lyrics.LrcParser
import kotlinx.coroutines.launch

@Composable
fun LyricsOverlay(
    song: Song,
    positionMs: Long,
    durationMs: Long,
    lyricsRepository: LyricsRepository,
    onSeekTo: (Long) -> Unit,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val lyricsData by lyricsRepository.observeLyricsForSong(song.id).collectAsState(initial = null)
    val listState = rememberLazyListState()

    var fontScale by remember { mutableStateOf(1.0f) }
    var autoScroll by remember { mutableStateOf(true) }
    var isFetching by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var manualPauseUntilMs by remember { mutableStateOf(0L) }

    val lines = lyricsData?.lines.orEmpty()
    val isSynced = lyricsData?.format == LyricsFormat.LRC && lines.any { it.timestampMs != null }
    val activeIndex = remember(lines, positionMs, durationMs, isSynced) {
        if (isSynced) {
            LrcParser.findActiveLineIndex(lines, positionMs)
        } else if (lines.isNotEmpty() && durationMs > 0L) {
            ((positionMs.toFloat() / durationMs.toFloat()) * (lines.size - 1)).toInt().coerceIn(0, lines.lastIndex)
        } else {
            -1
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            manualPauseUntilMs = System.currentTimeMillis() + 4000L
        }
    }

    LaunchedEffect(activeIndex, autoScroll) {
        val now = System.currentTimeMillis()
        if (autoScroll && now >= manualPauseUntilMs && activeIndex >= 0 && activeIndex < lines.size) {
            listState.animateScrollToItem((activeIndex - 3).coerceAtLeast(0))
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close Lyrics")
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(song.artistName, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row {
                    IconButton(onClick = { fontScale = (fontScale - 0.1f).coerceAtLeast(0.75f) }) {
                        Text("A-", style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(onClick = { fontScale = (fontScale + 0.1f).coerceAtMost(1.75f) }) {
                        Text("A+", style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(onClick = { showEditor = true }) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Edit Lyrics")
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (lines.isEmpty()) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.Lyrics, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("No lyrics saved for this track", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                enabled = !isFetching,
                                onClick = {
                                    scope.launch {
                                        isFetching = true
                                        lyricsRepository.fetchOnlineLyrics(song)
                                        isFetching = false
                                    }
                                }
                            ) {
                                Text(if (isFetching) "Searching..." else "Fetch Online Lyrics")
                            }
                            OutlinedButton(onClick = { showEditor = true }) {
                                Text("Add Manually / LRC")
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(lines) { index, line ->
                        val isActive = index == activeIndex
                        Text(
                            text = line.text.ifBlank { "♪" },
                            fontSize = ((if (isActive) 24 else 18) * fontScale).sp,
                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            },
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = line.timestampMs != null) {
                                    line.timestampMs?.let(onSeekTo)
                                }
                                .padding(vertical = 4.dp, horizontal = 8.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = autoScroll,
                    onClick = { autoScroll = !autoScroll },
                    label = { Text("Auto-scroll") }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        clipboard.getText()?.text?.let { pasted ->
                            scope.launch { lyricsRepository.importLrcContent(song.id, pasted) }
                        }
                    }) {
                        Text("Paste LRC")
                    }
                    TextButton(
                        enabled = !isFetching,
                        onClick = {
                            scope.launch {
                                isFetching = true
                                lyricsRepository.fetchOnlineLyrics(song)
                                isFetching = false
                            }
                        }
                    ) {
                        Text(if (isFetching) "Fetching..." else "Sync Online")
                    }
                }
            }
        }
    }

    if (showEditor) {
        var text by remember(lyricsData?.content) { mutableStateOf(lyricsData?.content ?: "") }
        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text("Edit Lyrics (Plain or [mm:ss.xx] LRC)") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().height(260.dp),
                    placeholder = { Text("[00:12.00] Line one\n[00:16.50] Line two") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val format = if (text.contains("[")) LyricsFormat.LRC else LyricsFormat.PLAIN
                        lyricsRepository.saveLyrics(song.id, format, text, source = "MANUAL")
                        showEditor = false
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditor = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun EmbeddedLyricsView(
    song: Song,
    positionMs: Long,
    durationMs: Long,
    lyricsRepository: LyricsRepository,
    onSeekTo: (Long) -> Unit,
    onCycleState: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val lyricsData by lyricsRepository.observeLyricsForSong(song.id).collectAsState(initial = null)
    val listState = rememberLazyListState()
    var isFetching by remember(song.id) { mutableStateOf(false) }
    var showEditor by remember(song.id) { mutableStateOf(false) }
    var manualPauseUntilMs by remember(song.id) { mutableStateOf(0L) }

    val lines = lyricsData?.lines.orEmpty()
    val isSynced = lyricsData?.format == LyricsFormat.LRC && lines.any { it.timestampMs != null }
    val activeIndex = remember(lines, positionMs, durationMs, isSynced) {
        if (isSynced) {
            LrcParser.findActiveLineIndex(lines, positionMs)
        } else if (lines.isNotEmpty() && durationMs > 0L) {
            ((positionMs.toFloat() / durationMs.toFloat()) * (lines.size - 1)).toInt().coerceIn(0, lines.lastIndex)
        } else {
            -1
        }
    }

    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            manualPauseUntilMs = System.currentTimeMillis() + 4000L
        }
    }

    LaunchedEffect(activeIndex, lines.size) {
        val now = System.currentTimeMillis()
        if (now >= manualPauseUntilMs && activeIndex >= 0 && activeIndex < lines.size) {
            listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
        }
    }

    Box(
        modifier = modifier
            .background(VibraColors.Card)
            .clickable(onClick = onCycleState)
    ) {
        if (lines.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    Icons.Rounded.Lyrics,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "No lyrics saved",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Tap empty area to return to artwork",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !isFetching,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        onClick = {
                            scope.launch {
                                isFetching = true
                                lyricsRepository.fetchOnlineLyrics(song)
                                isFetching = false
                            }
                        }
                    ) {
                        Text(if (isFetching) "Searching..." else "Fetch", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        onClick = { showEditor = true }
                    ) {
                        Text("Add / LRC", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 34.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(lines) { index, line ->
                    val isActive = index == activeIndex
                    Text(
                        text = line.text.ifBlank { "♪" },
                        fontSize = (if (isActive) 16 else 13).sp,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        },
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                val ts = line.timestampMs
                                if (ts != null) {
                                    onSeekTo(ts)
                                } else {
                                    onCycleState()
                                }
                            }
                            .padding(vertical = 3.dp, horizontal = 6.dp)
                    )
                }
            }
        }

        // Subtle tap-to-cycle badge so users can always leave lyrics even when every line is timestamped
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp)
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onCycleState)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    Icons.Rounded.Album,
                    contentDescription = "Back to Artwork",
                    modifier = Modifier.size(12.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    "Art",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }

    if (showEditor) {
        var text by remember(lyricsData?.content) { mutableStateOf(lyricsData?.content ?: "") }
        AlertDialog(
            onDismissRequest = { showEditor = false },
            title = { Text("Edit Lyrics (Plain or [mm:ss.xx] LRC)") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().height(260.dp),
                    placeholder = { Text("[00:12.00] Line one\n[00:16.50] Line two") }
                )
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        val format = if (text.contains("[")) LyricsFormat.LRC else LyricsFormat.PLAIN
                        lyricsRepository.saveLyrics(song.id, format, text, source = "MANUAL")
                        showEditor = false
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditor = false }) { Text("Cancel") }
            }
        )
    }
}
