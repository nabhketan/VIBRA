package com.vibra.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vibra.shared.domain.model.PlaybackState

@Composable
fun QueueDialog(
    state: PlaybackState,
    onDismiss: () -> Unit,
    onSkipToIndex: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onMoveItem: (Int, Int) -> Unit,
    onClearQueue: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Queue (${state.queue.size})")
                if (state.queue.isNotEmpty()) {
                    TextButton(onClick = onClearQueue) { Text("Clear") }
                }
            }
        },
        text = {
            if (state.queue.isEmpty()) {
                Text("Queue is empty.")
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp)) {
                    itemsIndexed(state.queue) { index, song ->
                        val isCurrent = index == state.currentIndex
                        ListItem(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSkipToIndex(index) },
                            colors = ListItemDefaults.colors(
                                containerColor = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                } else {
                                    MaterialTheme.colorScheme.surface
                                }
                            ),
                            headlineContent = {
                                Text(
                                    song.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            supportingContent = { Text(song.artistName, maxLines = 1) },
                            trailingContent = {
                                Row {
                                    IconButton(
                                        enabled = index > 0,
                                        onClick = { onMoveItem(index, index - 1) }
                                    ) {
                                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move Up", modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(
                                        enabled = index < state.queue.lastIndex,
                                        onClick = { onMoveItem(index, index + 1) }
                                    ) {
                                        Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move Down", modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { onRemoveAt(index) }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Remove", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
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
