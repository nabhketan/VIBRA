package com.vibra.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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

    val activePlaylist = selectedPlaylist
    if (activePlaylist != null) {
        val tracks by playlistRepository.observePlaylistTracks(activePlaylist.id).collectAsState(initial = emptyList())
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
                            Text(
                                if (playlist.description.isNotBlank()) "${playlist.trackCount} tracks • ${playlist.description}"
                                else "${playlist.trackCount} tracks",
                                style = MaterialTheme.typography.labelMedium,
                                color = VibraColors.TextSecondary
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

@Composable
private fun PlaylistDetailView(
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
    onRemoveTrack: (Song) -> Unit
) {
    val totalMs = remember(tracks) { tracks.sumOf { it.durationMs } }
    val totalMins = totalMs / 60_000L

    Column(modifier = Modifier.fillMaxSize()) {
        // Ambient Gradient Header
        Box(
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
                .padding(horizontal = 24.dp, vertical = 18.dp)
        ) {
            Column {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = VibraColors.TextPrimary)
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    ArtworkBox(tracks.firstOrNull()?.artworkUri, title, 128.dp, 18.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = VibraColors.TextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(description, style = MaterialTheme.typography.bodyMedium, color = VibraColors.TextSecondary)
                        Spacer(Modifier.height(4.dp))
                        Text("${tracks.size} tracks • ${totalMins}m", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                        if (canEditTracks) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(onClick = onAddTracks, shape = RoundedCornerShape(50)) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Tracks")
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledIconButton(
                            onClick = onPlayAll,
                            modifier = Modifier.size(50.dp),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = VibraColors.NeonCyan)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Play All", tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                        FilledIconButton(
                            onClick = onShufflePlay,
                            modifier = Modifier.size(50.dp),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = VibraColors.NeonPurple)
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }

        // Table Header
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("#", modifier = Modifier.width(34.dp), style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
            Text("Title", modifier = Modifier.weight(1.4f), style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
            Text("Album", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
            Text("Duration", modifier = Modifier.width(64.dp), style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
            Spacer(Modifier.width(if (canEditTracks) 120.dp else 72.dp))
        }
        HorizontalDivider(color = VibraColors.CardBorder, modifier = Modifier.padding(horizontal = 24.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(tracks, key = { _, s -> s.id }) { index, song ->
                val isPlayingRow = song.id == currentSongId
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isPlayingRow) VibraColors.CardSurfaceElevated else Color.Transparent)
                        .then(
                            if (isPlayingRow) Modifier.border(1.5.dp, VibraColors.NeonGradient, RoundedCornerShape(12.dp))
                            else Modifier
                        )
                        .clickable { onPlayTrack(song, index) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.width(30.dp), contentAlignment = Alignment.CenterStart) {
                            if (isPlayingRow) {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = VibraColors.NeonCyan, modifier = Modifier.size(18.dp))
                            } else {
                                Text("${index + 1}", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                            }
                        }
                        Column(modifier = Modifier.weight(1.4f)) {
                            Text(
                                song.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (isPlayingRow) VibraColors.NeonCyan else VibraColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(song.artistName, style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary, maxLines = 1)
                        }
                        Text(
                            song.albumTitle,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium,
                            color = VibraColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val durSec = (song.durationMs / 1000L).coerceAtLeast(0L)
                        Text(
                            "%d:%02d".format(durSec / 60L, durSec % 60L),
                            modifier = Modifier.width(58.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = VibraColors.TextSecondary
                        )
                        MiniWaveformGraphic(
                            active = isPlayingRow,
                            modifier = Modifier.width(64.dp).height(20.dp)
                        )
                        if (canEditTracks) {
                            IconButton(enabled = index > 0, onClick = { onMoveUp(index) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Up", modifier = Modifier.size(16.dp))
                            }
                            IconButton(enabled = index < tracks.lastIndex, onClick = { onMoveDown(index) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Down", modifier = Modifier.size(16.dp))
                            }
                            IconButton(onClick = { onRemoveTrack(song) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove", modifier = Modifier.size(16.dp))
                            }
                        }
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
