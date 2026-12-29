package com.vibra.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibra.shared.domain.interfaces.AudioPlayer
import com.vibra.shared.domain.interfaces.LyricsRepository
import com.vibra.shared.domain.model.LyricsFormat
import com.vibra.shared.domain.model.Song
import com.vibra.shared.lyrics.LrcEditorLine
import com.vibra.shared.lyrics.LrcParser
import com.vibra.shared.lyrics.LyricsSearchHelper
import com.vibra.shared.platform.PlatformActions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class LrcCreatorStep {
    LOADING,
    INPUT_TEXT,
    RECORD_TIMESTAMPS
}

@Composable
fun LrcCreatorScreen(
    initialSong: Song,
    audioPlayer: AudioPlayer,
    lyricsRepository: LyricsRepository,
    platformActions: PlatformActions,
    onClose: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val playbackState by audioPlayer.playbackState.collectAsState()
    // Keep the editing target locked to the track that opened the editor so a track change never writes to the wrong song
    var editingSong by remember { mutableStateOf(initialSong) }
    var step by remember { mutableStateOf(LrcCreatorStep.LOADING) }
    var rawLyricsText by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf<List<LrcEditorLine>>(emptyList()) }
    var selectedIndex by remember { mutableStateOf(0) }
    var isDirty by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var missingLineNumbers by remember { mutableStateOf<List<Int>>(emptyList()) }
    var isSaving by remember { mutableStateOf(false) }
    var showRestartConfirm by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var hasExistingSyncedLrc by remember { mutableStateOf(false) }
    var existingLrcPath by remember { mutableStateOf<String?>(null) }
    var livePositionMs by remember { mutableStateOf(audioPlayer.getCurrentPositionMs()) }

    val listState = rememberLazyListState()

    // Sample the real audio engine position for display smoothness while playing
    // (Record always calls audioPlayer.getCurrentPositionMs() directly at click time.)
    LaunchedEffect(playbackState.isPlaying, playbackState.currentSong?.id) {
        livePositionMs = audioPlayer.getCurrentPositionMs()
        while (playbackState.isPlaying) {
            delay(50L)
            livePositionMs = audioPlayer.getCurrentPositionMs()
        }
    }
    LaunchedEffect(playbackState.positionMs) {
        if (!playbackState.isPlaying) {
            livePositionMs = playbackState.positionMs
        }
    }

    // Load existing lyrics for editing instead of starting blank
    LaunchedEffect(editingSong.id) {
        step = LrcCreatorStep.LOADING
        errorMessage = null
        statusMessage = null
        missingLineNumbers = emptyList()
        isDirty = false
        val existing = runCatching { lyricsRepository.getLyricsForSong(editingSong.id) }.getOrNull()
        if (existing != null) {
            existingLrcPath = existing.filePath
            val parsed = LrcParser.parseEditableLines(existing.content)
            val hasTimestamps = existing.format == LyricsFormat.LRC && parsed.any { it.timestampMs != null }
            hasExistingSyncedLrc = hasTimestamps
            if (hasTimestamps && parsed.isNotEmpty()) {
                lines = parsed
                rawLyricsText = parsed.joinToString("\n") { it.text }
                selectedIndex = parsed.indexOfFirst { it.timestampMs == null }.takeIf { it >= 0 } ?: 0
                step = LrcCreatorStep.RECORD_TIMESTAMPS
            } else {
                rawLyricsText = parsed.joinToString("\n") { it.text }.ifBlank { existing.content }
                lines = emptyList()
                selectedIndex = 0
                step = LrcCreatorStep.INPUT_TEXT
            }
        } else {
            hasExistingSyncedLrc = false
            existingLrcPath = null
            rawLyricsText = ""
            lines = emptyList()
            selectedIndex = 0
            step = LrcCreatorStep.INPUT_TEXT
        }
    }

    LaunchedEffect(selectedIndex, step, lines.size) {
        if (step == LrcCreatorStep.RECORD_TIMESTAMPS && lines.isNotEmpty() && selectedIndex in lines.indices) {
            listState.animateScrollToItem((selectedIndex - 2).coerceAtLeast(0))
        }
    }

    val recordedCount = lines.count { it.timestampMs != null }
    val trackSwitched = playbackState.currentSong?.id != null && playbackState.currentSong?.id != editingSong.id
    val displayDurationMs = if (playbackState.currentSong?.id == editingSong.id && playbackState.durationMs > 0L) {
        playbackState.durationMs
    } else {
        editingSong.durationMs
    }
    val hasValidArtist = editingSong.artistName.isNotBlank() &&
        !editingSong.artistName.equals("Unknown Artist", ignoreCase = true)
    val hasValidAlbum = editingSong.albumTitle.isNotBlank() &&
        !editingSong.albumTitle.equals("Unknown Album", ignoreCase = true)

    fun attemptClose() {
        if (isDirty) {
            showDiscardConfirm = true
        } else {
            onClose()
        }
    }

    fun recordLineAtIndex(idx: Int) {
        if (idx !in lines.indices) return
        if (trackSwitched) {
            errorMessage = "Playback is currently on a different song. Switch back to \"${editingSong.title}\" before recording timestamps."
            return
        }
        val exactPosMs = audioPlayer.getCurrentPositionMs().coerceAtLeast(0L)
        livePositionMs = exactPosMs
        val updated = lines.toMutableList()
        val target = updated[idx]
        updated[idx] = target.copy(timestampMs = exactPosMs)
        lines = updated
        isDirty = true
        missingLineNumbers = missingLineNumbers.filter { it != target.lineNumber }
        errorMessage = null
        statusMessage = "Recorded [${LrcParser.formatTimestamp(exactPosMs)}] for line ${target.lineNumber}"
        selectedIndex = LrcParser.nextUnrecordedIndex(updated, idx)
    }

    fun clearLineTimestamp(idx: Int) {
        if (idx !in lines.indices) return
        val updated = lines.toMutableList()
        val target = updated[idx]
        updated[idx] = target.copy(timestampMs = null)
        lines = updated
        isDirty = true
        selectedIndex = idx
        statusMessage = "Cleared timestamp for line ${target.lineNumber}"
    }

    fun saveAndFinish() {
        if (isSaving) return
        val validation = LrcParser.validateLrcLines(lines, displayDurationMs)
        if (!validation.isValid) {
            missingLineNumbers = validation.missingLineNumbers
            errorMessage = validation.errorMessage
            val firstMissing = validation.missingLineNumbers.firstOrNull()
            if (firstMissing != null) {
                val idx = lines.indexOfFirst { it.lineNumber == firstMissing }
                if (idx >= 0) selectedIndex = idx
            }
            return
        }
        missingLineNumbers = emptyList()
        errorMessage = null
        isSaving = true
        scope.launch {
            val lrcContent = LrcParser.buildLrcContent(
                lines = lines,
                title = editingSong.title,
                artist = editingSong.artistName,
                album = editingSong.albumTitle
            )
            val fileResult = platformActions.saveLrcFile(editingSong.id, lrcContent)
            if (fileResult.isFailure) {
                isSaving = false
                errorMessage = "Could not save local .lrc file: ${fileResult.exceptionOrNull()?.message ?: "Storage error"}. Your work is still here."
                return@launch
            }
            val savedPath = fileResult.getOrNull()
            val dbResult = lyricsRepository.saveSyncedLrc(
                songId = editingSong.id,
                lrcContent = lrcContent,
                filePath = savedPath,
                source = "LRC_CREATOR"
            )
            isSaving = false
            if (dbResult.isFailure) {
                errorMessage = "Saved file but database update failed: ${dbResult.exceptionOrNull()?.message ?: "DB error"}. Your work is still here."
                return@launch
            }
            isDirty = false
            onSaved()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = VibraColors.Bg
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            val isWide = maxWidth >= 680.dp
            val hPad = if (isWide) 24.dp else 14.dp

            Column(modifier = Modifier.fillMaxSize()) {
                // Top Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(VibraColors.Sidebar)
                        .padding(horizontal = hPad - 6.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(onClick = { attemptClose() }) {
                            Icon(
                                Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Close LRC Creator",
                                tint = VibraColors.TextPrimary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "LRC Creator",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = VibraColors.TextPrimary,
                                maxLines = 1
                            )
                            Text(
                                text = if (hasExistingSyncedLrc) "Editing saved LRC" else "Create synchronized lyrics",
                                style = MaterialTheme.typography.labelSmall,
                                color = VibraColors.TextSecondary,
                                maxLines = 1
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                val url = LyricsSearchHelper.buildLyricsSearchUrl(editingSong)
                                if (url == null) {
                                    errorMessage = "Cannot search online: track title is missing."
                                } else {
                                    val result = platformActions.openUrlInBrowser(url)
                                    if (result.isSuccess) {
                                        val q = LyricsSearchHelper.buildLyricsSearchQuery(editingSong).orEmpty()
                                        statusMessage = "Opened browser search for \"$q\". Paste the lyrics here."
                                        errorMessage = null
                                    } else {
                                        errorMessage = "Could not open browser: ${result.exceptionOrNull()?.message ?: "Unavailable"}"
                                    }
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (isWide) "Search Online" else "Web", maxLines = 1, softWrap = false)
                        }
                        if (step == LrcCreatorStep.RECORD_TIMESTAMPS) {
                            Button(
                                enabled = !isSaving,
                                onClick = { saveAndFinish() },
                                colors = ButtonDefaults.buttonColors(containerColor = VibraColors.Accent),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text(if (isSaving) "Saving..." else "Done", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
                HorizontalDivider(color = VibraColors.Border)

                // Song Info Card
                Surface(
                    color = VibraColors.Card,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, VibraColors.Border),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = editingSong.title.ifBlank { "Untitled Track" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = VibraColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = buildList {
                                if (hasValidArtist) add(editingSong.artistName)
                                if (hasValidAlbum) add(editingSong.albumTitle)
                                if (displayDurationMs > 0L) add(formatMmSs(displayDurationMs))
                            }.joinToString(" • ")
                            if (meta.isNotBlank()) {
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = VibraColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (step == LrcCreatorStep.RECORD_TIMESTAMPS && lines.isNotEmpty()) {
                            Surface(
                                color = if (recordedCount == lines.size) Color(0x263DD6C0) else VibraColors.CardActive,
                                shape = RoundedCornerShape(999.dp)
                            ) {
                                Text(
                                    text = "$recordedCount / ${lines.size} synced",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (recordedCount == lines.size) VibraColors.GenreLofi else VibraColors.Accent,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Track switch warning banner
                if (trackSwitched) {
                    Surface(
                        color = Color(0x33FFA73A),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = hPad).padding(bottom = 8.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Playback changed to \"${playbackState.currentSong?.title ?: "another track"}\". Unsaved edits are still for \"${editingSong.title}\".",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFFFE0B2),
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )
                            TextButton(
                                onClick = {
                                    playbackState.currentSong?.let { newSong ->
                                        editingSong = newSong
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Switch", color = Color(0xFFFFA73A))
                            }
                        }
                    }
                }

                // Error / Status Feedback
                if (errorMessage != null) {
                    Surface(
                        color = Color(0x33FF6352),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = hPad).padding(bottom = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Warning, contentDescription = null, tint = Color(0xFFFF6352), modifier = Modifier.size(18.dp))
                            Text(errorMessage!!, style = MaterialTheme.typography.labelSmall, color = Color(0xFFFFB4AB), modifier = Modifier.weight(1f))
                        }
                    }
                } else if (statusMessage != null) {
                    Text(
                        text = statusMessage!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = VibraColors.GenreLofi,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = hPad + 2.dp).padding(bottom = 6.dp)
                    )
                }

                // Main Content Area
                when (step) {
                    LrcCreatorStep.LOADING -> {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = VibraColors.Accent)
                        }
                    }

                    LrcCreatorStep.INPUT_TEXT -> {
                        Column(
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = hPad),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Paste unsynchronized lyrics below (one line per lyric, no timestamps needed).",
                                style = MaterialTheme.typography.bodySmall,
                                color = VibraColors.TextSecondary
                            )
                            OutlinedTextField(
                                value = rawLyricsText,
                                onValueChange = {
                                    rawLyricsText = it
                                    isDirty = true
                                    errorMessage = null
                                },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                placeholder = {
                                    Text(
                                        "Never gonna give you up\nNever gonna let you down\nNever gonna run around and desert you\nNever gonna make you cry"
                                    )
                                },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = VibraColors.Accent,
                                    unfocusedBorderColor = VibraColors.Border,
                                    focusedTextColor = VibraColors.TextPrimary,
                                    unfocusedTextColor = VibraColors.TextPrimary
                                )
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (lines.isNotEmpty()) {
                                    OutlinedButton(onClick = { step = LrcCreatorStep.RECORD_TIMESTAMPS }) {
                                        Text("Back to Timestamps")
                                    }
                                }
                                Button(
                                    onClick = {
                                        val splitLines = LrcParser.splitRawLyrics(rawLyricsText)
                                        if (splitLines.isEmpty()) {
                                            errorMessage = "Please paste at least one non-empty lyric line first."
                                            return@Button
                                        }
                                        // Preserve existing timestamp only if the exact line matches in order when editing text
                                        val prevByText = lines.filter { it.timestampMs != null }
                                            .groupBy { it.text.trim().lowercase() }
                                            .mapValues { it.value.toMutableList() }
                                        lines = splitLines.mapIndexed { idx, txt ->
                                            val matched = prevByText[txt.trim().lowercase()]?.removeFirstOrNull()?.timestampMs
                                            LrcEditorLine(lineNumber = idx + 1, text = txt, timestampMs = matched)
                                        }
                                        selectedIndex = lines.indexOfFirst { it.timestampMs == null }.takeIf { it >= 0 } ?: 0
                                        missingLineNumbers = emptyList()
                                        errorMessage = null
                                        statusMessage = "Created ${lines.size} lyric lines. Press Play and tap Record on each line as it is sung."
                                        isDirty = true
                                        step = LrcCreatorStep.RECORD_TIMESTAMPS
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = VibraColors.Accent)
                                ) {
                                    Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Create LRC")
                                }
                            }
                        }
                    }

                    LrcCreatorStep.RECORD_TIMESTAMPS -> {
                        val progress = if (lines.isNotEmpty()) recordedCount.toFloat() / lines.size.toFloat() else 0f
                        LinearProgressIndicator(
                            progress = { progress },
                            color = if (recordedCount == lines.size && lines.isNotEmpty()) VibraColors.GenreLofi else VibraColors.Accent,
                            trackColor = VibraColors.CardActive,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = hPad).height(4.dp).clip(RoundedCornerShape(999.dp))
                        )
                        Spacer(Modifier.height(6.dp))

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = hPad, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(lines, key = { idx, line -> "${line.lineNumber}_$idx" }) { idx, line ->
                                val isSelected = idx == selectedIndex
                                val isRecorded = line.timestampMs != null
                                val isMissingWarning = line.lineNumber in missingLineNumbers
                                val borderColor = when {
                                    isMissingWarning -> Color(0xFFFF6352)
                                    isSelected -> VibraColors.Accent
                                    isRecorded -> VibraColors.GenreLofi.copy(alpha = 0.45f)
                                    else -> VibraColors.Border
                                }
                                val bgColor = when {
                                    isSelected -> VibraColors.CardActive
                                    isRecorded -> Color(0x143DD6C0)
                                    else -> VibraColors.Card
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(bgColor)
                                        .border(if (isSelected || isMissingWarning) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
                                        .clickable { selectedIndex = idx }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    // Line number badge
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    isSelected -> VibraColors.Accent
                                                    isRecorded -> VibraColors.GenreLofi.copy(alpha = 0.25f)
                                                    else -> VibraColors.Sidebar
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${line.lineNumber}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) Color.White else if (isRecorded) VibraColors.GenreLofi else VibraColors.TextSecondary
                                        )
                                    }

                                    // Lyric text + timestamp status
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = line.text,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                            color = VibraColors.TextPrimary
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = if (isRecorded) {
                                                    "[${LrcParser.formatTimestamp(line.timestampMs!!)}]"
                                                } else {
                                                    "Not recorded"
                                                },
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                                color = when {
                                                    isMissingWarning -> Color(0xFFFF6352)
                                                    isRecorded -> VibraColors.GenreLofi
                                                    else -> VibraColors.TextSecondary
                                                }
                                            )
                                            if (isRecorded) {
                                                Icon(
                                                    Icons.Rounded.CheckCircle,
                                                    contentDescription = "Recorded",
                                                    tint = VibraColors.GenreLofi,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }

                                    if (isRecorded) {
                                        IconButton(
                                            onClick = { clearLineTimestamp(idx) },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Close,
                                                contentDescription = "Clear timestamp",
                                                tint = VibraColors.TextSecondary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }

                                    Button(
                                        onClick = {
                                            selectedIndex = idx
                                            recordLineAtIndex(idx)
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isSelected) VibraColors.Accent else if (isRecorded) VibraColors.Sidebar else VibraColors.CardActive,
                                            contentColor = Color.White
                                        ),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.FiberManualRecord,
                                            contentDescription = null,
                                            tint = if (isSelected) Color(0xFFFF6352) else Color.White.copy(alpha = 0.8f),
                                            modifier = Modifier.size(12.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            if (isRecorded) "Re-rec" else "Record",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }

                        // Integrated playback & synchronization controls dock (uses VIBRA's existing AudioPlayer)
                        Surface(
                            color = VibraColors.Sidebar,
                            tonalElevation = 6.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = hPad, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                HorizontalDivider(color = VibraColors.Border)
                                // Seekbar with exact centisecond readout
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = LrcParser.formatTimestamp(livePositionMs),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = VibraColors.Accent
                                    )
                                    val sliderFraction = if (displayDurationMs > 0L) {
                                        (livePositionMs.toFloat() / displayDurationMs.toFloat()).coerceIn(0f, 1f)
                                    } else 0f
                                    Slider(
                                        value = sliderFraction,
                                        onValueChange = { frac ->
                                            if (displayDurationMs > 0L) {
                                                val target = (frac * displayDurationMs).toLong()
                                                livePositionMs = target
                                                scope.launch { audioPlayer.seekTo(target) }
                                            }
                                        },
                                        modifier = Modifier.weight(1f).height(26.dp)
                                    )
                                    Text(
                                        text = formatMmSs(displayDurationMs),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = VibraColors.TextSecondary
                                    )
                                }

                                // Controls row: Prev line, Play/Pause, Next line, Restart, Edit Text
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        IconButton(
                                            enabled = selectedIndex > 0,
                                            onClick = { selectedIndex = (selectedIndex - 1).coerceAtLeast(0) }
                                        ) {
                                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous line", tint = VibraColors.TextPrimary)
                                        }
                                        FilledIconButton(
                                            onClick = { scope.launch { audioPlayer.togglePlayPause() } },
                                            modifier = Modifier.size(44.dp),
                                            shape = CircleShape,
                                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = VibraColors.Accent)
                                        ) {
                                            Icon(
                                                if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                contentDescription = "Play/Pause",
                                                tint = Color.White
                                            )
                                        }
                                        IconButton(
                                            enabled = selectedIndex < lines.lastIndex,
                                            onClick = { selectedIndex = (selectedIndex + 1).coerceAtMost(lines.lastIndex) }
                                        ) {
                                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next line", tint = VibraColors.TextPrimary)
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                rawLyricsText = lines.joinToString("\n") { it.text }
                                                step = LrcCreatorStep.INPUT_TEXT
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(if (isWide) "Edit Text" else "Text", style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                                        }
                                        OutlinedButton(
                                            onClick = { showRestartConfirm = true },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                            border = BorderStroke(1.dp, Color(0xFFFF6352).copy(alpha = 0.6f))
                                        ) {
                                            Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = Color(0xFFFF6352), modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Restart", color = Color(0xFFFF6352), style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRestartConfirm) {
        AlertDialog(
            onDismissRequest = { showRestartConfirm = false },
            title = { Text("Restart synchronization?") },
            text = {
                Text("Restart synchronization? All recorded timestamps in this editing session will be cleared.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6352)),
                    onClick = {
                        showRestartConfirm = false
                        scope.launch {
                            audioPlayer.pause()
                            audioPlayer.seekTo(0L)
                        }
                        livePositionMs = 0L
                        lines = lines.map { it.copy(timestampMs = null) }
                        selectedIndex = 0
                        missingLineNumbers = emptyList()
                        errorMessage = null
                        statusMessage = "Synchronization reset to Line 1 at 00:00.00. Saved LRC file is unchanged."
                        isDirty = true
                    }
                ) {
                    Text("Restart")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestartConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("Discard unsaved changes?") },
            text = { Text("You have unsaved lyrics or timestamps in this session. Discard them and return to the player?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF6352)),
                    onClick = {
                        showDiscardConfirm = false
                        onClose()
                    }
                ) {
                    Text("Discard")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) { Text("Keep Editing") }
            }
        )
    }
}

private fun formatMmSs(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "${minutes}:${seconds.toString().padStart(2, '0')}"
}
