package com.vibra.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vibra.shared.domain.interfaces.LyricsRepository
import com.vibra.shared.domain.model.LyricsFormat
import com.vibra.shared.domain.model.Song
import com.vibra.shared.lyrics.LrcParser
import com.vibra.shared.lyrics.LyricsSearchHelper
import com.vibra.shared.platform.PlatformActions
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
fun FullWindowLyricsView(
    song: Song,
    lyricsRepository: LyricsRepository,
    platformActions: PlatformActions,
    positionMs: Long,
    onSeekTo: (Long) -> Unit,
    onOpenLrcCreator: () -> Unit,
    onReturnToVisualizer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val lyricsData by lyricsRepository.observeLyricsForSong(song.id).collectAsState(initial = null)
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    var browserStatus by remember(song.id) { mutableStateOf<String?>(null) }
    var browserError by remember(song.id) { mutableStateOf<String?>(null) }
    var lastScrolledIndex by remember(song.id) { mutableStateOf(-1) }
    val noIndicationSource = remember { MutableInteractionSource() }

    val lines = lyricsData?.lines.orEmpty()
    // Only treat lyrics as synchronized when real LRC timestamps exist — never fake sync for plain text
    val isSynced = lyricsData?.format == LyricsFormat.LRC && lines.any { it.timestampMs != null }
    val activeIndex = remember(lines, positionMs, isSynced) {
        if (isSynced) {
            LrcParser.findActiveLineIndex(lines, positionMs)
        } else {
            -1
        }
    }

    // Reset scroll tracking when lyrics change (e.g. newly created LRC loaded)
    LaunchedEffect(lyricsData?.id, lyricsData?.updatedAt) {
        lastScrolledIndex = -1
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = noIndicationSource,
                indication = null,
                onClick = onReturnToVisualizer
            )
    ) {
        val isWide = maxWidth >= 600.dp
        val activeFontSize = if (isWide) 28.sp else 21.sp
        val inactiveFontSize = if (isWide) 20.sp else 16.sp
        val plainFontSize = if (isWide) 20.sp else 16.sp
        val lineSpacing = if (isWide) 18.dp else 14.dp
        val horizontalPadding = if (isWide) 64.dp else 28.dp
        val halfViewport = maxHeight / 2f
        val fallbackItemHeightPx = with(density) { (activeFontSize.value * 1.35f).dp.roundToPx() + 4.dp.roundToPx() }

        // Keep the active lyric line vertically centred; only scroll when the active line index actually changes
        LaunchedEffect(activeIndex, isSynced, halfViewport) {
            if (isSynced && activeIndex >= 0 && activeIndex < lines.size && activeIndex != lastScrolledIndex) {
                val measuredHeight = listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index == activeIndex }
                    ?.size
                    ?: fallbackItemHeightPx
                val centerScrollOffset = (measuredHeight / 2).coerceAtLeast(0)
                if (lastScrolledIndex < 0) {
                    listState.scrollToItem(index = activeIndex, scrollOffset = centerScrollOffset)
                } else {
                    listState.animateScrollToItem(index = activeIndex, scrollOffset = centerScrollOffset)
                }
                lastScrolledIndex = activeIndex
            }
        }

        val textShadow = remember {
            Shadow(
                color = Color.Black.copy(alpha = 0.85f),
                offset = Offset(0f, 2f),
                blurRadius = 10f
            )
        }

        if (lines.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalPadding, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "No lyrics available for this track",
                    style = (if (isWide) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium).copy(
                        shadow = textShadow
                    ),
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Tap anywhere to return to visualizer",
                    style = MaterialTheme.typography.bodyMedium.copy(shadow = textShadow),
                    color = Color.White.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                        onClick = {
                            val url = LyricsSearchHelper.buildLyricsSearchUrl(song)
                            if (url == null) {
                                browserError = "Cannot search online: song title is missing."
                                browserStatus = null
                            } else {
                                val res = platformActions.openUrlInBrowser(url)
                                if (res.isSuccess) {
                                    val query = LyricsSearchHelper.buildLyricsSearchQuery(song).orEmpty()
                                    browserStatus = "Opened browser search for \"$query\". Copy the lyrics, then tap Add / Edit LRC."
                                    browserError = null
                                } else {
                                    browserError = "Could not open browser: ${res.exceptionOrNull()?.message ?: "Unavailable"}"
                                    browserStatus = null
                                }
                            }
                        }
                    ) {
                        Text("Fetch Online")
                    }
                    OutlinedButton(
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                        onClick = onOpenLrcCreator
                    ) {
                        Text("Add / Edit LRC")
                    }
                }
                if (browserError != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = browserError!!,
                        style = MaterialTheme.typography.labelMedium.copy(shadow = textShadow),
                        color = Color(0xFFFFB4AB),
                        textAlign = TextAlign.Center
                    )
                } else if (browserStatus != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = browserStatus!!,
                        style = MaterialTheme.typography.labelMedium.copy(shadow = textShadow),
                        color = Color(0xFF9DEAE0),
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = if (isSynced) halfViewport else 28.dp,
                    bottom = if (isSynced) halfViewport else 28.dp
                ),
                verticalArrangement = Arrangement.spacedBy(lineSpacing),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                itemsIndexed(lines) { index, line ->
                    val isActive = isSynced && index == activeIndex
                    val lineTimestampMs = line.timestampMs?.takeIf { isSynced && it >= 0L }
                    val textColor = when {
                        !isSynced -> Color.White.copy(alpha = 0.90f)
                        isActive -> Color.White
                        index < activeIndex -> Color.White.copy(alpha = 0.46f)
                        else -> Color.White.copy(alpha = 0.62f)
                    }
                    val fontSize = when {
                        !isSynced -> plainFontSize
                        isActive -> activeFontSize
                        else -> inactiveFontSize
                    }
                    Text(
                        text = line.text.ifBlank { "♪" },
                        fontSize = fontSize,
                        lineHeight = (fontSize.value * 1.35f).sp,
                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                        color = textColor,
                        textAlign = TextAlign.Center,
                        style = LocalTextStyle.current.copy(shadow = textShadow),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                if (lineTimestampMs != null) {
                                    onSeekTo(lineTimestampMs)
                                    val measuredHeight = listState.layoutInfo.visibleItemsInfo
                                        .firstOrNull { it.index == index }
                                        ?.size
                                        ?: fallbackItemHeightPx
                                    lastScrolledIndex = index
                                    scope.launch {
                                        listState.animateScrollToItem(
                                            index = index,
                                            scrollOffset = (measuredHeight / 2).coerceAtLeast(0)
                                        )
                                    }
                                } else {
                                    onReturnToVisualizer()
                                }
                            }
                            .padding(vertical = 2.dp, horizontal = 6.dp)
                    )
                }
            }
        }
    }
}
