package com.vibra.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibra.shared.domain.interfaces.OnlineTrackResult
import com.vibra.shared.domain.interfaces.PlaylistRepository
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.SavedStream
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import com.vibra.shared.domain.model.StreamValidationStatus
import com.vibra.shared.online.DirectUrlProvider
import com.vibra.shared.online.InternetArchiveProvider
import com.vibra.shared.online.OnlineMusicRepository
import kotlinx.coroutines.launch
import java.util.UUID

enum class OnlineSection(val label: String) {
    SEARCH_ONLINE("Search Online"),
    ADD_URL("Add Music URL"),
    SAVED_TRACKS("Saved Online Tracks"),
    RECENT_ONLINE("Recently Played Online"),
    ONLINE_PLAYLISTS("Online Playlists")
}

@Composable
fun OnlineMusicScreen(
    directUrlProvider: DirectUrlProvider,
    internetArchiveProvider: InternetArchiveProvider,
    onlineMusicRepository: OnlineMusicRepository,
    playlistRepository: PlaylistRepository,
    playlists: List<Playlist>,
    recentOnlineSongs: List<Song>,
    onPlaySong: (Song, List<Song>, Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    val savedStreams by onlineMusicRepository.observeSavedStreams().collectAsState(initial = emptyList())
    var activeSection by remember { mutableStateOf(OnlineSection.ADD_URL) }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(OnlineSection.entries) { section ->
                FilterChip(
                    selected = activeSection == section,
                    onClick = { activeSection = section },
                    label = { Text(section.label) }
                )
            }
        }
        Spacer(Modifier.height(14.dp))

        when (activeSection) {
            OnlineSection.ADD_URL -> AddMusicUrlView(
                directUrlProvider = directUrlProvider,
                onSaveAndOptionalPlay = { stream, playNow ->
                    scope.launch {
                        val song = onlineMusicRepository.saveStream(stream)
                        if (playNow) {
                            onPlaySong(song, listOf(song), 0)
                        }
                    }
                }
            )
            OnlineSection.SEARCH_ONLINE -> SearchOnlineView(
                internetArchiveProvider = internetArchiveProvider,
                onPlayResult = { result ->
                    val url = result.streamUrl ?: return@SearchOnlineView
                    scope.launch {
                        val stream = SavedStream(
                            id = UUID.nameUUIDFromBytes(url.toByteArray()).toString(),
                            sourceUrl = url,
                            title = result.title,
                            artist = result.artist,
                            artworkUrl = result.artworkUrl,
                            durationMs = result.durationMs,
                            providerName = result.providerName,
                            lastValidationStatus = StreamValidationStatus.VALID,
                            lastValidatedAt = System.currentTimeMillis()
                        )
                        val song = onlineMusicRepository.saveStream(stream)
                        onPlaySong(song, listOf(song), 0)
                    }
                }
            )
            OnlineSection.SAVED_TRACKS -> SavedOnlineTracksView(
                streams = savedStreams,
                playlists = playlists,
                onPlayStream = { stream ->
                    val song = directUrlProvider.toSong(stream)
                    onPlaySong(song, listOf(song), 0)
                },
                onEditStream = { updated ->
                    scope.launch { onlineMusicRepository.saveStream(updated) }
                },
                onDeleteStream = { id ->
                    scope.launch { onlineMusicRepository.deleteStream(id) }
                },
                onAddToPlaylist = { playlistId, stream ->
                    scope.launch {
                        val song = onlineMusicRepository.saveStream(stream)
                        playlistRepository.addTrackToPlaylist(playlistId, song.id)
                    }
                }
            )
            OnlineSection.RECENT_ONLINE -> {
                val filtered = recentOnlineSongs.filter { it.sourceType != SourceType.LOCAL }
                if (filtered.isEmpty()) {
                    Text("No recently played online tracks yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    SongList(
                        songs = filtered,
                        currentSongId = null,
                        onPlaySong = onPlaySong,
                        onToggleFavorite = {}
                    )
                }
            }
            OnlineSection.ONLINE_PLAYLISTS -> {
                if (playlists.isEmpty()) {
                    Text("Create a playlist in Playlists to add online tracks.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(playlists, key = { it.id }) { pl ->
                            ListItem(
                                modifier = Modifier.clip(RoundedCornerShape(12.dp)),
                                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                                leadingContent = { Icon(Icons.Rounded.CloudQueue, contentDescription = null) },
                                headlineContent = { Text(pl.name) },
                                supportingContent = { Text("${pl.trackCount} tracks") }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddMusicUrlView(
    directUrlProvider: DirectUrlProvider,
    onSaveAndOptionalPlay: (SavedStream, Boolean) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var urlInput by remember { mutableStateOf("") }
    var isValidating by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var validatedStream by remember { mutableStateOf<SavedStream?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Add Direct Audio URL", style = MaterialTheme.typography.titleLarge)
        Text(
            "Supports direct HTTP/HTTPS audio streams (MP3, M4A, WAV, OGG, FLAC). Webpage URLs are rejected.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = urlInput,
                onValueChange = {
                    urlInput = it
                    errorMessage = null
                    validatedStream = null
                },
                modifier = Modifier.weight(1f),
                placeholder = { Text("https://example.com/audio.mp3") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp)
            )
            OutlinedButton(onClick = {
                clipboard.getText()?.text?.let {
                    urlInput = it
                    errorMessage = null
                    validatedStream = null
                }
            }) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Paste")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                enabled = urlInput.isNotBlank() && !isValidating,
                onClick = {
                    scope.launch {
                        isValidating = true
                        errorMessage = null
                        val result = directUrlProvider.validateAndResolveUrl(urlInput)
                        isValidating = false
                        result.onSuccess { stream ->
                            validatedStream = stream
                        }.onFailure { err ->
                            errorMessage = err.message ?: "Validation failed"
                        }
                    }
                }
            ) {
                Text(if (isValidating) "Validating..." else "Validate URL")
            }

            if (urlInput.isNotBlank()) {
                TextButton(onClick = {
                    urlInput = ""
                    errorMessage = null
                    validatedStream = null
                }) {
                    Text("Cancel")
                }
            }
        }

        if (errorMessage != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text(
                    text = errorMessage ?: "",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        val stream = validatedStream
        if (stream != null) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Validated Stream (${stream.mimeType ?: "audio"})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(stream.title, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = {
                            onSaveAndOptionalPlay(stream, false)
                            urlInput = ""
                            validatedStream = null
                        }) {
                            Text("Add to Library")
                        }
                        Button(onClick = {
                            onSaveAndOptionalPlay(stream, true)
                            urlInput = ""
                            validatedStream = null
                        }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play Now")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchOnlineView(
    internetArchiveProvider: InternetArchiveProvider,
    onPlayResult: (OnlineTrackResult) -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<OnlineTrackResult>>(emptyList()) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search Internet Archive (CC / Public Domain)...") },
                singleLine = true
            )
            Button(
                enabled = query.isNotBlank() && !isSearching,
                onClick = {
                    scope.launch {
                        isSearching = true
                        results = internetArchiveProvider.search(query.trim(), 15)
                        isSearching = false
                    }
                }
            ) {
                Text(if (isSearching) "Searching..." else "Search")
            }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(results, key = { it.id }) { item ->
                ListItem(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = item.isPlayable) { onPlayResult(item) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                    headlineContent = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = {
                        Text(
                            item.limitationNote ?: "${item.artist} • ${item.providerName}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    trailingContent = {
                        if (item.isPlayable) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Play")
                        } else {
                            Icon(Icons.Rounded.Block, contentDescription = "Unavailable")
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun SavedOnlineTracksView(
    streams: List<SavedStream>,
    playlists: List<Playlist>,
    onPlayStream: (SavedStream) -> Unit,
    onEditStream: (SavedStream) -> Unit,
    onDeleteStream: (String) -> Unit,
    onAddToPlaylist: (String, SavedStream) -> Unit
) {
    var filter by remember { mutableStateOf("") }
    var editingStream by remember { mutableStateOf<SavedStream?>(null) }
    var playlistTarget by remember { mutableStateOf<SavedStream?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = filter,
            onValueChange = { filter = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Filter saved online tracks...") },
            singleLine = true
        )

        val visible = streams.filter {
            filter.isBlank() || it.title.contains(filter, true) || it.artist.contains(filter, true)
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(visible, key = { it.id }) { stream ->
                ListItem(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPlayStream(stream) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                    headlineContent = { Text(stream.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("${stream.artist} • ${stream.providerName}", maxLines = 1) },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { playlistTarget = stream }) {
                                Icon(Icons.Rounded.PlaylistAdd, contentDescription = "Add to Playlist")
                            }
                            IconButton(onClick = { editingStream = stream }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit")
                            }
                            IconButton(onClick = { onDeleteStream(stream.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete")
                            }
                        }
                    }
                )
            }
        }
    }

    val toEdit = editingStream
    if (toEdit != null) {
        var title by remember(toEdit.id) { mutableStateOf(toEdit.title) }
        var artist by remember(toEdit.id) { mutableStateOf(toEdit.artist) }
        AlertDialog(
            onDismissRequest = { editingStream = null },
            title = { Text("Edit Track Metadata") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                    OutlinedTextField(value = artist, onValueChange = { artist = it }, label = { Text("Artist") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    onEditStream(toEdit.copy(title = title.trim(), artist = artist.trim()))
                    editingStream = null
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingStream = null }) { Text("Cancel") }
            }
        )
    }

    val plStream = playlistTarget
    if (plStream != null) {
        AlertDialog(
            onDismissRequest = { playlistTarget = null },
            title = { Text("Add to Playlist") },
            text = {
                LazyColumn {
                    items(playlists, key = { it.id }) { pl ->
                        ListItem(
                            modifier = Modifier.clickable {
                                onAddToPlaylist(pl.id, plStream)
                                playlistTarget = null
                            },
                            headlineContent = { Text(pl.name) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { playlistTarget = null }) { Text("Close") }
            }
        )
    }
}
