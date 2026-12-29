package com.vibra.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.launch

data class SongMetadataUpdate(
    val songId: String,
    val title: String,
    val artistName: String,
    val albumTitle: String,
    val albumArtist: String?,
    val genre: String?,
    val year: Int?,
    val trackNumber: Int?,
    val discNumber: Int?,
    val composer: String?,
    val artworkUri: String?
)

data class SongMetadataEditorActions(
    val onPickImage: (((String) -> Unit) -> Unit)? = null,
    val onSaveMetadata: suspend (SongMetadataUpdate) -> Result<Song>
)

val LocalSongMetadataEditorActions = staticCompositionLocalOf<SongMetadataEditorActions?> { null }

@Composable
fun SongMoreMenuButton(
    song: Song,
    playlists: List<Playlist>,
    onPlayNow: (Song) -> Unit,
    onPlayNext: (Song) -> Unit,
    onAddToQueue: (Song) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onAddToPlaylist: (String, Song) -> Unit,
    onGoToAlbum: (String) -> Unit,
    onGoToArtist: (String) -> Unit,
    onShare: (Song) -> Unit = {},
    onOpenWith: (Song) -> Unit = {},
    onEditLyrics: ((Song) -> Unit)? = null,
    onSelect: ((Song) -> Unit)? = null,
    showQueueActions: Boolean = true,
    onRemoveFromLibrary: (Song) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var expanded by remember { mutableStateOf(false) }
    var showPlaylistPicker by remember { mutableStateOf(false) }
    var showSongInfo by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "More options", tint = VibraColors.TextSecondary)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (showQueueActions) {
                DropdownMenuItem(
                    text = { Text("Play now") },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, contentDescription = null) },
                    onClick = { expanded = false; onPlayNow(song) }
                )
                DropdownMenuItem(
                    text = { Text("Play next") },
                    leadingIcon = { Icon(Icons.Rounded.QueuePlayNext, contentDescription = null) },
                    onClick = { expanded = false; onPlayNext(song) }
                )
                DropdownMenuItem(
                    text = { Text("Add to queue") },
                    leadingIcon = { Icon(Icons.Rounded.AddToQueue, contentDescription = null) },
                    onClick = { expanded = false; onAddToQueue(song) }
                )
            }
            DropdownMenuItem(
                text = { Text(if (song.isFavorite) "Remove from favourites" else "Add to favourites") },
                leadingIcon = { Icon(if (song.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, contentDescription = null) },
                onClick = { expanded = false; onToggleFavorite(song) }
            )
            DropdownMenuItem(
                text = { Text("Add to playlist") },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null) },
                onClick = { expanded = false; showPlaylistPicker = true }
            )
            DropdownMenuItem(
                text = { Text("Go to album") },
                leadingIcon = { Icon(Icons.Rounded.Album, contentDescription = null) },
                onClick = { expanded = false; onGoToAlbum(song.albumTitle) }
            )
            DropdownMenuItem(
                text = { Text("Go to artist") },
                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                onClick = { expanded = false; onGoToArtist(song.artistName) }
            )
            DropdownMenuItem(
                text = { Text("Song info") },
                leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                onClick = { expanded = false; showSongInfo = true }
            )
            if (onEditLyrics != null) {
                DropdownMenuItem(
                    text = { Text("Add / Edit LRC") },
                    leadingIcon = { Icon(Icons.Rounded.Lyrics, contentDescription = null) },
                    onClick = { expanded = false; onEditLyrics(song) }
                )
            }
            if (onSelect != null) {
                DropdownMenuItem(
                    text = { Text("Select") },
                    leadingIcon = { Icon(Icons.Rounded.CheckCircleOutline, contentDescription = null) },
                    onClick = { expanded = false; onSelect(song) }
                )
            }
            DropdownMenuItem(
                text = { Text("Share") },
                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                onClick = {
                    expanded = false
                    onShare(song)
                }
            )
            DropdownMenuItem(
                text = { Text("Open with") },
                leadingIcon = { Icon(Icons.Rounded.OpenInNew, contentDescription = null) },
                onClick = {
                    expanded = false
                    onOpenWith(song)
                }
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Remove from library") },
                leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                onClick = { expanded = false; showRemoveConfirm = true }
            )
        }
    }

    if (showPlaylistPicker) {
        AlertDialog(
            onDismissRequest = { showPlaylistPicker = false },
            title = { Text("Add to Playlist") },
            text = {
                if (playlists.isEmpty()) {
                    Text("Create a playlist first in the Playlists screen.")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(playlists, key = { it.id }) { pl ->
                            ListItem(
                                modifier = Modifier.clickable {
                                    onAddToPlaylist(pl.id, song)
                                    showPlaylistPicker = false
                                },
                                headlineContent = { Text(pl.name) },
                                supportingContent = { Text("${pl.trackCount} tracks") }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlaylistPicker = false }) { Text("Close") }
            }
        )
    }

    if (showSongInfo) {
        SongInfoEditorDialog(
            song = song,
            editorActions = LocalSongMetadataEditorActions.current,
            onDismiss = { showSongInfo = false }
        )
    }

    if (showRemoveConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            title = { Text("Remove from Library?") },
            text = { Text("\"${song.title}\" will be removed from your VIBRA library. The file on disk will NOT be deleted.") },
            confirmButton = {
                Button(onClick = {
                    onRemoveFromLibrary(song)
                    showRemoveConfirm = false
                }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun SongInfoEditorDialog(
    song: Song,
    editorActions: SongMetadataEditorActions?,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val totalSec = (song.durationMs / 1000L).coerceAtLeast(0L)
    var title by remember(song.id) { mutableStateOf(song.title) }
    var artist by remember(song.id) { mutableStateOf(song.artistName) }
    var album by remember(song.id) { mutableStateOf(song.albumTitle) }
    var albumArtist by remember(song.id) { mutableStateOf(song.albumArtist.orEmpty()) }
    var genre by remember(song.id) { mutableStateOf(song.genre.orEmpty()) }
    var yearText by remember(song.id) { mutableStateOf(song.year?.toString().orEmpty()) }
    var trackText by remember(song.id) { mutableStateOf(song.trackNumber?.toString().orEmpty()) }
    var discText by remember(song.id) { mutableStateOf(song.discNumber?.toString().orEmpty()) }
    var composer by remember(song.id) { mutableStateOf(song.composer.orEmpty()) }
    var artworkUri by remember(song.id) { mutableStateOf(song.artworkUri) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editorActions != null) "Edit Song Info" else "Song Info") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Cover artwork preview + local image picker
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DefaultVibraArtwork(artworkUri, title.ifBlank { song.title }, 76.dp, 12.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                        Text("Cover Artwork", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (editorActions?.onPickImage != null) {
                                OutlinedButton(
                                    onClick = {
                                        editorActions.onPickImage.invoke { pickedUri ->
                                            artworkUri = pickedUri
                                            errorMsg = null
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("Choose Image", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            if (!artworkUri.isNullOrBlank() && editorActions != null) {
                                TextButton(
                                    onClick = { artworkUri = null },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Clear", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        Text(
                            "Audio file on disk is kept untouched.",
                            style = MaterialTheme.typography.labelSmall,
                            color = VibraColors.TextSecondary
                        )
                    }
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFF6352)
                    )
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; errorMsg = null },
                    label = { Text("Song Title *") },
                    singleLine = true,
                    enabled = editorActions != null,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist") },
                    singleLine = true,
                    enabled = editorActions != null,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text("Album") },
                    singleLine = true,
                    enabled = editorActions != null,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = albumArtist,
                    onValueChange = { albumArtist = it },
                    label = { Text("Album Artist") },
                    singleLine = true,
                    enabled = editorActions != null,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = genre,
                    onValueChange = { genre = it },
                    label = { Text("Genre") },
                    singleLine = true,
                    enabled = editorActions != null,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = yearText,
                        onValueChange = { yearText = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text("Year") },
                        singleLine = true,
                        enabled = editorActions != null,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = trackText,
                        onValueChange = { trackText = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text("Track #") },
                        singleLine = true,
                        enabled = editorActions != null,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = discText,
                        onValueChange = { discText = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("Disc #") },
                        singleLine = true,
                        enabled = editorActions != null,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = composer,
                    onValueChange = { composer = it },
                    label = { Text("Composer") },
                    singleLine = true,
                    enabled = editorActions != null,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(color = VibraColors.Border)
                Text(
                    "Duration: %d:%02d • Source: %s".format(totalSec / 60L, totalSec % 60L, song.sourceType.name),
                    style = MaterialTheme.typography.labelSmall,
                    color = VibraColors.TextSecondary
                )
                Text(
                    "Path: ${song.filePath}",
                    style = MaterialTheme.typography.labelSmall,
                    color = VibraColors.TextSecondary
                )
            }
        },
        confirmButton = {
            if (editorActions != null) {
                Button(
                    enabled = !isSaving,
                    onClick = {
                        val cleanTitle = title.trim()
                        if (cleanTitle.isEmpty()) {
                            errorMsg = "Song title cannot be empty."
                            return@Button
                        }
                        val parsedYear = yearText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
                        if (yearText.isNotBlank() && (parsedYear == null || parsedYear !in 1000..2100)) {
                            errorMsg = "Enter a valid 4-digit release year."
                            return@Button
                        }
                        val parsedTrack = trackText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
                        val parsedDisc = discText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
                        isSaving = true
                        scope.launch {
                            val result = editorActions.onSaveMetadata(
                                SongMetadataUpdate(
                                    songId = song.id,
                                    title = cleanTitle,
                                    artistName = artist,
                                    albumTitle = album,
                                    albumArtist = albumArtist,
                                    genre = genre,
                                    year = parsedYear,
                                    trackNumber = parsedTrack,
                                    discNumber = parsedDisc,
                                    composer = composer,
                                    artworkUri = artworkUri
                                )
                            )
                            isSaving = false
                            if (result.isSuccess) {
                                onDismiss()
                            } else {
                                errorMsg = result.exceptionOrNull()?.message ?: "Could not save song information."
                            }
                        }
                    }
                ) { Text(if (isSaving) "Saving..." else "Save") }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (editorActions != null) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}
