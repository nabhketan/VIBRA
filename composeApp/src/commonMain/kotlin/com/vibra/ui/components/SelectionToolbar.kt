package com.vibra.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibra.shared.domain.model.Playlist
import com.vibra.shared.domain.model.Song
import com.vibra.shared.selection.BulkActionResult

@Composable
fun SelectionTopToolbar(
    selectedCount: Int,
    totalCount: Int,
    onSelectAll: () -> Unit,
    onDeselectAll: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        color = VibraColors.CardActive,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, VibraColors.Accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f)
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Selection Mode", tint = VibraColors.TextPrimary)
                }
                Text(
                    text = "$selectedCount song${if (selectedCount == 1) "" else "s"} selected",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = VibraColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (selectedCount < totalCount && totalCount > 0) {
                    TextButton(onClick = onSelectAll) {
                        Text("Select All", maxLines = 1, softWrap = false, color = VibraColors.Accent)
                    }
                }
                if (selectedCount > 0) {
                    TextButton(onClick = onDeselectAll) {
                        Text("Deselect All", maxLines = 1, softWrap = false, color = VibraColors.TextSecondary)
                    }
                }
            }
        }
    }
}

@Composable
fun BulkActionBar(
    enabled: Boolean,
    isExecuting: Boolean,
    onDelete: () -> Unit,
    onRemoveFromLibrary: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onCreatePlaylist: () -> Unit
) {
    Surface(
        color = VibraColors.Sidebar,
        tonalElevation = 6.dp,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, VibraColors.Border, RoundedCornerShape(14.dp))
    ) {
        if (isExecuting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = VibraColors.Accent)
        }
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item {
                Button(
                    enabled = enabled && !isExecuting,
                    onClick = onAddToPlaylist,
                    colors = ButtonDefaults.buttonColors(containerColor = VibraColors.Accent)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add to Playlist", maxLines = 1, softWrap = false)
                }
            }
            item {
                OutlinedButton(
                    enabled = enabled && !isExecuting,
                    onClick = onCreatePlaylist
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New Playlist", maxLines = 1, softWrap = false)
                }
            }
            item {
                OutlinedButton(
                    enabled = enabled && !isExecuting,
                    onClick = onRemoveFromLibrary
                ) {
                    Icon(Icons.Rounded.RemoveCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Remove", maxLines = 1, softWrap = false)
                }
            }
            item {
                Button(
                    enabled = enabled && !isExecuting,
                    onClick = onDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFD93838),
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
fun BulkResultBanner(
    result: BulkActionResult,
    onOpenPlaylist: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val borderColor = if (result.hasFailures) Color(0xFFFFA73A) else VibraColors.Accent
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(VibraColors.CardActive)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    if (result.hasFailures) Icons.Rounded.Warning else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = borderColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(result.message, style = MaterialTheme.typography.bodySmall, color = VibraColors.TextPrimary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (result.createdPlaylistId != null && onOpenPlaylist != null) {
                    TextButton(onClick = onOpenPlaylist) {
                        Text("Open", maxLines = 1, softWrap = false, color = VibraColors.Accent)
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = VibraColors.TextSecondary, modifier = Modifier.size(16.dp))
                }
            }
        }
        if (result.failedItems.isNotEmpty()) {
            result.failedItems.take(3).forEach { (item, reason) ->
                Text(
                    "• $item: $reason",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFFFC178),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (result.failedItems.size > 3) {
                Text(
                    "...and ${result.failedItems.size - 3} more failed",
                    style = MaterialTheme.typography.labelSmall,
                    color = VibraColors.TextSecondary
                )
            }
        }
    }
}

@Composable
fun ConfirmBulkDeleteDialog(
    selectedCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = Color(0xFFFF6352)) },
        title = { Text("Delete $selectedCount song${if (selectedCount == 1) "" else "s"}?") },
        text = {
            Text(
                "Deleting $selectedCount selected song${if (selectedCount == 1) "" else "s"} may permanently remove " +
                    "the underlying audio file${if (selectedCount == 1) "" else "s"} from your device and remove them " +
                    "from your library and playlists. This action cannot be undone.\n\n" +
                    "To keep your files on disk, choose \"Remove\" instead."
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD93838), contentColor = Color.White)
            ) {
                Text("Delete Permanently", maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ConfirmBulkRemoveDialog(
    selectedCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove $selectedCount song${if (selectedCount == 1) "" else "s"} from Library?") },
        text = {
            Text(
                "Selected tracks will be removed from VIBRA's library and playlists, " +
                    "but your original audio files will remain untouched on disk."
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text("Remove from Library", maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun BulkAddToPlaylistDialog(
    playlists: List<Playlist>,
    selectedCount: Int,
    onSelectPlaylist: (Playlist) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add $selectedCount song${if (selectedCount == 1) "" else "s"} to Playlist") },
        text = {
            if (playlists.isEmpty()) {
                Text("No existing playlists yet. Use \"New Playlist\" to create one.")
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(playlists, key = { it.id }) { pl ->
                        ListItem(
                            modifier = Modifier.clickable { onSelectPlaylist(pl) },
                            headlineContent = { Text(pl.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text("${pl.trackCount} tracks") },
                            leadingContent = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, tint = VibraColors.Accent) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun BulkCreatePlaylistDialog(
    selectedSongs: List<Song>,
    existingPlaylistNames: Set<String>,
    onConfirm: (name: String, description: String, artworkUri: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    val artworkOptions = remember(selectedSongs) {
        selectedSongs.mapNotNull { it.artworkUri }.distinct().take(6)
    }
    var selectedArtwork by remember(artworkOptions) { mutableStateOf(artworkOptions.firstOrNull()) }

    val trimmed = name.trim()
    val isDuplicate = trimmed.isNotEmpty() && existingPlaylistNames.any { it.equals(trimmed, ignoreCase = true) }
    val isValid = trimmed.isNotEmpty() && !isDuplicate

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Playlist (${selectedSongs.size} songs)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist Name") },
                    isError = isDuplicate,
                    supportingText = if (isDuplicate) {
                        { Text("A playlist with this name already exists") }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (artworkOptions.isNotEmpty()) {
                    Text("Cover artwork", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(artworkOptions) { uri ->
                            val isChosen = uri == selectedArtwork
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(
                                        width = if (isChosen) 2.dp else 1.dp,
                                        color = if (isChosen) VibraColors.Accent else VibraColors.Border,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { selectedArtwork = uri }
                            ) {
                                DefaultVibraArtwork(uri, "Cover", 48.dp, 8.dp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = isValid,
                onClick = { onConfirm(trimmed, description.trim(), selectedArtwork) }
            ) {
                Text("Create", maxLines = 1, softWrap = false)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
