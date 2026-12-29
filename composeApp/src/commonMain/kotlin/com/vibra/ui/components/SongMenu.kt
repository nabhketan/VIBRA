package com.vibra.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.Song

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
        val totalSec = (song.durationMs / 1000L).coerceAtLeast(0L)
        AlertDialog(
            onDismissRequest = { showSongInfo = false },
            title = { Text("Song Info") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Title: ${song.title}")
                    Text("Artist: ${song.artistName}")
                    Text("Album: ${song.albumTitle}")
                    Text("Duration: %d:%02d".format(totalSec / 60L, totalSec % 60L))
                    if (!song.genre.isNullOrBlank()) Text("Genre: ${song.genre}")
                    if (song.year != null) Text("Year: ${song.year}")
                    Text("Source: ${song.sourceType.name}")
                    Text("Path: ${song.filePath}")
                }
            },
            confirmButton = {
                TextButton(onClick = { showSongInfo = false }) { Text("Close") }
            }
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
