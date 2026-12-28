package com.vibra.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibra.shared.domain.interfaces.PlaylistRepository
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.Song
import com.vibra.ui.components.GlassCard
import com.vibra.ui.components.GradientPillButton
import com.vibra.ui.components.MiniWaveformGraphic
import com.vibra.ui.components.VibraColors
import kotlinx.coroutines.launch

@Composable
fun PlaylistsScreen(
    playlists: List<Playlist>,
    allSongs: List<Song>,
    favorites: List<Song>,
    mostPlayed: List<Song>,
    recentlyAdded: List<Song>,
    currentSongId: String? = null,
    playlistRepository: PlaylistRepository,
    onPlaySong: (Song, List<Song>, Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var selectedSmartTitle by remember { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Playlist?>(null) }
    var showAddTracksDialog by remember { mutableStateOf(false) }

    if (selectedSmartTitle != null) {
        val smartSongs = when (selectedSmartTitle) {
            "Favorites" -> favorites
            "Most Played" -> mostPlayed
            "Recently Added" -> recentlyAdded
            else -> emptyList()
        }
        PlaylistDetailView(
            title = selectedSmartTitle ?: "",
            description = "Smart Playlist • Auto-updated",
            tracks = smartSongs,
            currentSongId = currentSongId,
            canEditTracks = false,
            onBack = { selectedSmartTitle = null },
            onAddTracks = {},
            onPlayAll = { if (smartSongs.isNotEmpty()) onPlaySong(smartSongs.first(), smartSongs, 0) },
            onShufflePlay = {
                if (smartSongs.isNotEmpty()) {
                    val shuffled = smartSongs.shuffled()
                    onPlaySong(shuffled.first(), shuffled, 0)
                }
            },
            onPlayTrack = { song, idx -> onPlaySong(song, smartSongs, idx) },
            onMoveUp = {},
            onMoveDown = {},
            onRemoveTrack = {}
        )
        return
    }

    val activePlaylist = selectedPlaylist?.let { sel -> playlists.firstOrNull { it.id == sel.id } ?: sel }
    if (activePlaylist != null) {
        val tracks by remember(activePlaylist.id) {
            playlistRepository.observePlaylistTracks(activePlaylist.id)
        }.collectAsState(initial = emptyList())
        PlaylistDetailView(
            title = activePlaylist.name,
            description = activePlaylist.description.ifBlank { "Personal Playlist" },
            tracks = tracks,
            currentSongId = currentSongId,
            canEditTracks = true,
            onBack = { selectedPlaylist = null },
            onAddTracks = { showAddTracksDialog = true },
            onPlayAll = { if (tracks.isNotEmpty()) onPlaySong(tracks.first(), tracks, 0) },
            onShufflePlay = {
                if (tracks.isNotEmpty()) {
                    val shuffled = tracks.shuffled()
                    onPlaySong(shuffled.first(), shuffled, 0)
                }
            },
            onPlayTrack = { song, idx -> onPlaySong(song, tracks, idx) },
            onMoveUp = { index ->
                if (index > 0) {
                    val ids = tracks.map { it.id }.toMutableList()
                    val moved = ids.removeAt(index)
                    ids.add(index - 1, moved)
                    scope.launch { playlistRepository.reorderPlaylistTracks(activePlaylist.id, ids) }
                }
            },
            onMoveDown = { index ->
                if (index < tracks.lastIndex) {
                    val ids = tracks.map { it.id }.toMutableList()
                    val moved = ids.removeAt(index)
                    ids.add(index + 1, moved)
                    scope.launch { playlistRepository.reorderPlaylistTracks(activePlaylist.id, ids) }
                }
            },
            onRemoveTrack = { song ->
                scope.launch { playlistRepository.removeTrackFromPlaylist(activePlaylist.id, song.id) }
            }
        )

        if (showAddTracksDialog) {
            AlertDialog(
                onDismissRequest = { showAddTracksDialog = false },
                title = { Text("Add Tracks to ${activePlaylist.name}") },
                text = {
                    val existingIds = tracks.map { it.id }.toSet()
                    val available = allSongs.filter { it.id !in existingIds }
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(available, key = { it.id }) { song ->
                            ListItem(
                                modifier = Modifier.clickable {
                                    scope.launch { playlistRepository.addTrackToPlaylist(activePlaylist.id, song.id) }
                                },
                                headlineContent = { Text(song.title, maxLines = 1) },
                                supportingContent = { Text(song.artistName, maxLines = 1) },
                                trailingContent = { Icon(Icons.Rounded.AddCircleOutline, contentDescription = null) }
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showAddTracksDialog = false }) { Text("Done") }
                }
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Playlists", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("${playlists.size} custom playlists", style = MaterialTheme.typography.bodyMedium, color = VibraColors.TextSecondary)
            }
            GradientPillButton(text = "+ New Playlist", onClick = { showCreateDialog = true })
        }

        Spacer(Modifier.height(16.dp))
        Text("Smart Playlists", style = MaterialTheme.typography.titleMedium, color = VibraColors.TextSecondary)
        Spacer(Modifier.height(8.dp))
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { SmartPlaylistChip("Favorites", favorites.size) { selectedSmartTitle = "Favorites" } }
            item { SmartPlaylistChip("Most Played", mostPlayed.size) { selectedSmartTitle = "Most Played" } }
            item { SmartPlaylistChip("Recently Added", recentlyAdded.size) { selectedSmartTitle = "Recently Added" } }
        }

        Spacer(Modifier.height(20.dp))
        Text("Your Playlists", style = MaterialTheme.typography.titleMedium, color = VibraColors.TextSecondary)
        Spacer(Modifier.height(10.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(playlists, key = { it.id }) { playlist ->
                GlassCard(onClick = { selectedPlaylist = playlist }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(VibraColors.NeonGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = Color.White)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(playlist.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            val cleanDesc = stripEmbeddedTrackStats(playlist.description)
                            Text(
                                if (cleanDesc.isNotBlank()) "${playlist.trackCount} ${if (playlist.trackCount == 1) "track" else "tracks"} • $cleanDesc"
                                else "${playlist.trackCount} ${if (playlist.trackCount == 1) "track" else "tracks"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = VibraColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { renameTarget = playlist }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit", tint = VibraColors.TextSecondary)
                        }
                        IconButton(onClick = { scope.launch { playlistRepository.deletePlaylist(playlist.id) } }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = VibraColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var description by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create Playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Description (optional)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        scope.launch { playlistRepository.createPlaylist(name.trim(), description.trim()) }
                        showCreateDialog = false
                    }
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") }
            }
        )
    }

    val editing = renameTarget
    if (editing != null) {
        var name by remember(editing.id) { mutableStateOf(editing.name) }
        var description by remember(editing.id) { mutableStateOf(editing.description) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Edit Playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Description") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (name.isNotBlank()) {
                        scope.launch {
                            playlistRepository.updatePlaylistDetails(editing.id, name.trim(), description.trim(), editing.artworkUri)
                        }
                        renameTarget = null
                    }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }
}

internal fun stripEmbeddedTrackStats(description: String): String {
    return description
        .replace(Regex("""\s*•?\s*\d+\s+tracks?(?:\s*•\s*\d+\s*m(?:ins?)?)?""", RegexOption.IGNORE_CASE), "")
        .trim()
        .trim('•', ' ')
}

internal fun formatPlaylistDetails(description: String, trackCount: Int, totalMinutes: Long): String {
    val cleanDesc = stripEmbeddedTrackStats(description)
    val trackWord = if (trackCount == 1) "track" else "tracks"
    val stats = "$trackCount $trackWord • ${totalMinutes}m"
    return if (cleanDesc.isNotBlank()) "$cleanDesc • $stats" else stats
}

@Composable
internal fun PlaylistDetailView(
    title: String,
    description: String,
    tracks: List<Song>,
    currentSongId: String?,
    canEditTracks: Boolean,
    onBack: () -> Unit,
    onAddTracks: () -> Unit,
    onPlayAll: () -> Unit,
    onShufflePlay: () -> Unit,
    onPlayTrack: (Song, Int) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onRemoveTrack: (Song) -> Unit,
    listState: LazyListState = rememberLazyListState()
) {
    val totalMs = remember(tracks) { tracks.sumOf { it.durationMs } }
    val totalMins = totalMs / 60_000L
    val detailsText = remember(description, tracks.size, totalMins) {
        formatPlaylistDetails(description, tracks.size, totalMins)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 600.dp
        val showAlbumCol = maxWidth >= 700.dp
        val showWaveformCol = maxWidth >= 768.dp
        val horizontalPadding = if (isWide) 24.dp else 16.dp

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = if (isWide) 32.dp else 96.dp)
        ) {
            // Scrollable Ambient Gradient Header (no fixed height)
            item(key = "playlist_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    VibraColors.NeonPurple.copy(alpha = 0.28f),
                                    VibraColors.BgDeep
                                )
                            )
                        )
                        .padding(horizontal = horizontalPadding, vertical = 14.dp)
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = VibraColors.TextPrimary
                        )
                    }
                    Spacer(Modifier.height(8.dp))

                    if (!isWide) {
                        // Narrow (< 600dp): vertically stacked and centered
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            ArtworkBox(tracks.firstOrNull()?.artworkUri, title, 160.dp, 20.dp)
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = title,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = VibraColors.TextPrimary,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = detailsText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = VibraColors.TextSecondary,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledIconButton(
                                    onClick = onPlayAll,
                                    enabled = tracks.isNotEmpty(),
                                    modifier = Modifier.size(52.dp),
                                    shape = CircleShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = VibraColors.NeonCyan)
                                ) {
                                    Icon(
                                        Icons.Rounded.PlayArrow,
                                        contentDescription = "Play All",
                                        tint = Color.White,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                                FilledIconButton(
                                    onClick = onShufflePlay,
                                    enabled = tracks.isNotEmpty(),
                                    modifier = Modifier.size(52.dp),
                                    shape = CircleShape,
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = VibraColors.NeonPurple)
                                ) {
                                    Icon(
                                        Icons.Rounded.Shuffle,
                                        contentDescription = "Shuffle",
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            if (canEditTracks) {
                                Spacer(Modifier.height(12.dp))
                                OutlinedButton(onClick = onAddTracks, shape = RoundedCornerShape(50)) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Add Tracks")
                                }
                            }
                        }
                    } else {
                        // Wide (>= 600dp): cover art left, title + details + buttons stacked in remaining width
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(24.dp)
                        ) {
                            ArtworkBox(tracks.firstOrNull()?.artworkUri, title, 160.dp, 20.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = VibraColors.TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = detailsText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = VibraColors.TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(16.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilledIconButton(
                                        onClick = onPlayAll,
                                        enabled = tracks.isNotEmpty(),
                                        modifier = Modifier.size(50.dp),
                                        shape = CircleShape,
                                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = VibraColors.NeonCyan)
                                    ) {
                                        Icon(
                                            Icons.Rounded.PlayArrow,
                                            contentDescription = "Play All",
                                            tint = Color.White,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    FilledIconButton(
                                        onClick = onShufflePlay,
                                        enabled = tracks.isNotEmpty(),
                                        modifier = Modifier.size(50.dp),
                                        shape = CircleShape,
                                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = VibraColors.NeonPurple)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Shuffle,
                                            contentDescription = "Shuffle",
                                            tint = Color.White,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                    if (canEditTracks) {
                                        Spacer(Modifier.width(4.dp))
                                        OutlinedButton(onClick = onAddTracks, shape = RoundedCornerShape(50)) {
                                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Add Tracks", maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }

            // Track List Header (compact divider on narrow, columns on wide)
            item(key = "track_list_header") {
                if (isWide) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPadding + 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("#", modifier = Modifier.width(30.dp), style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                        Text("Title", modifier = Modifier.weight(1.4f), style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                        if (showAlbumCol) {
                            Text("Album", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                        }
                        Text("Duration", modifier = Modifier.width(60.dp), style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, textAlign = TextAlign.End)
                        if (showWaveformCol) {
                            Spacer(Modifier.width(78.dp))
                        }
                        if (canEditTracks) {
                            Spacer(Modifier.width(92.dp))
                        }
                    }
                }
                HorizontalDivider(
                    color = VibraColors.CardBorder,
                    modifier = Modifier.padding(horizontal = horizontalPadding)
                )
                Spacer(Modifier.height(6.dp))
            }

            if (tracks.isEmpty()) {
                item(key = "empty_tracks") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontalPadding, vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = null,
                                tint = VibraColors.TextSecondary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                "No tracks in this playlist yet",
                                style = MaterialTheme.typography.bodyMedium,
                                color = VibraColors.TextSecondary
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(tracks, key = { idx, s -> "${s.id}_$idx" }) { index, song ->
                    val isPlayingRow = song.id == currentSongId
                    PlaylistTrackRow(
                        index = index,
                        song = song,
                        isPlayingRow = isPlayingRow,
                        isWide = isWide,
                        showAlbumCol = showAlbumCol,
                        showWaveformCol = showWaveformCol,
                        canEditTracks = canEditTracks,
                        canMoveUp = index > 0,
                        canMoveDown = index < tracks.lastIndex,
                        horizontalPadding = horizontalPadding,
                        onClick = { onPlayTrack(song, index) },
                        onMoveUp = { onMoveUp(index) },
                        onMoveDown = { onMoveDown(index) },
                        onRemove = { onRemoveTrack(song) }
                    )
                }
            }

            item(key = "bottom_nav_inset") {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}

@Composable
private fun PlaylistTrackRow(
    index: Int,
    song: Song,
    isPlayingRow: Boolean,
    isWide: Boolean,
    showAlbumCol: Boolean,
    showWaveformCol: Boolean,
    canEditTracks: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onRemove: () -> Unit
) {
    val durSec = (song.durationMs / 1000L).coerceAtLeast(0L)
    val durationText = "%d:%02d".format(durSec / 60L, durSec % 60L)
    var showRowMenu by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding - 4.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isPlayingRow) VibraColors.CardSurfaceElevated else Color.Transparent)
            .then(
                if (isPlayingRow) Modifier.border(1.5.dp, VibraColors.NeonGradient, RoundedCornerShape(12.dp))
                else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        if (!isWide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    ArtworkBox(song.artworkUri, song.title, 44.dp, 8.dp)
                    if (isPlayingRow) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black.copy(alpha = 0.45f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.GraphicEq,
                                contentDescription = "Playing",
                                tint = VibraColors.NeonCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (isPlayingRow) VibraColors.NeonCyan else VibraColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = song.artistName,
                        style = MaterialTheme.typography.labelMedium,
                        color = VibraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = durationText,
                    style = MaterialTheme.typography.labelMedium,
                    color = VibraColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false
                )
                if (canEditTracks) {
                    Box {
                        IconButton(
                            onClick = { showRowMenu = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = "Track options",
                                tint = VibraColors.TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        DropdownMenu(expanded = showRowMenu, onDismissRequest = { showRowMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Move Up") },
                                enabled = canMoveUp,
                                leadingIcon = { Icon(Icons.Rounded.ArrowUpward, contentDescription = null) },
                                onClick = { showRowMenu = false; onMoveUp() }
                            )
                            DropdownMenuItem(
                                text = { Text("Move Down") },
                                enabled = canMoveDown,
                                leadingIcon = { Icon(Icons.Rounded.ArrowDownward, contentDescription = null) },
                                onClick = { showRowMenu = false; onMoveDown() }
                            )
                            DropdownMenuItem(
                                text = { Text("Remove from Playlist") },
                                leadingIcon = { Icon(Icons.Rounded.Close, contentDescription = null) },
                                onClick = { showRowMenu = false; onRemove() }
                            )
                        }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.width(30.dp), contentAlignment = Alignment.CenterStart) {
                    if (isPlayingRow) {
                        Icon(
                            Icons.Rounded.GraphicEq,
                            contentDescription = "Playing",
                            tint = VibraColors.NeonCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = VibraColors.TextSecondary
                        )
                    }
                }
                Row(
                    modifier = Modifier.weight(1.4f).padding(end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ArtworkBox(song.artworkUri, song.title, 40.dp, 8.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (isPlayingRow) VibraColors.NeonCyan else VibraColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = song.artistName,
                            style = MaterialTheme.typography.labelMedium,
                            color = VibraColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (showAlbumCol) {
                    Text(
                        text = song.albumTitle,
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = VibraColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = durationText,
                    modifier = Modifier.width(60.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = VibraColors.TextSecondary,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false
                )
                if (showWaveformCol) {
                    Spacer(Modifier.width(14.dp))
                    MiniWaveformGraphic(
                        active = isPlayingRow,
                        modifier = Modifier.width(64.dp).height(20.dp)
                    )
                }
                if (canEditTracks) {
                    Spacer(Modifier.width(8.dp))
                    IconButton(enabled = canMoveUp, onClick = onMoveUp, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move Up", modifier = Modifier.size(16.dp))
                    }
                    IconButton(enabled = canMoveDown, onClick = onMoveDown, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move Down", modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun SmartPlaylistChip(title: String, count: Int, onClick: () -> Unit) {
    GlassCard(cornerRadius = 50.dp, onClick = onClick) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = VibraColors.NeonCyan, modifier = Modifier.size(16.dp))
            Text(
                "$title ($count)",
                style = MaterialTheme.typography.labelLarge,
                color = VibraColors.TextPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
