package com.vibra.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File

@Composable
fun AddFolderAndDevicesDialog(
    watchedFolders: List<String>,
    onScanPath: (String) -> Unit,
    onRemoveFolder: (String) -> Unit,
    onBrowseNativePicker: () -> Unit,
    onDismiss: () -> Unit
) {
    val roots = remember {
        runCatching { File.listRoots()?.toList().orEmpty() }.getOrDefault(emptyList())
    }
    val userMusic = remember {
        File(System.getProperty("user.home"), "Music").takeIf { it.exists() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Folder & Connected Drives") },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text("Local & Connected Storage Drives", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Select a drive or browse to a folder (USB drives appear as drive letters on Windows, or via Android SAF).",
                        style = MaterialTheme.typography.labelMedium,
                        color = VibraColors.TextSecondary
                    )
                }

                if (userMusic != null) {
                    item {
                        ListItem(
                            modifier = Modifier.clickable {
                                onScanPath(userMusic.absolutePath)
                                onDismiss()
                            },
                            leadingContent = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null, tint = VibraColors.Accent) },
                            headlineContent = { Text("My Music") },
                            supportingContent = { Text(userMusic.absolutePath) }
                        )
                    }
                }

                items(roots) { root ->
                    ListItem(
                        modifier = Modifier.clickable {
                            onScanPath(root.absolutePath)
                            onDismiss()
                        },
                        leadingContent = {
                            Icon(
                                if (root.absolutePath.startsWith("C", ignoreCase = true)) Icons.Rounded.Storage else Icons.Rounded.Usb,
                                contentDescription = null,
                                tint = VibraColors.Accent
                            )
                        },
                        headlineContent = { Text("Drive ${root.absolutePath}") },
                        supportingContent = { Text("Scan subfolders on ${root.absolutePath}") }
                    )
                }

                if (watchedFolders.isNotEmpty()) {
                    item {
                        HorizontalDivider()
                        Spacer(Modifier.height(6.dp))
                        Text("Watched Folders", style = MaterialTheme.typography.titleMedium)
                    }
                    items(watchedFolders) { folder ->
                        ListItem(
                            headlineContent = { Text(folder, maxLines = 1) },
                            trailingContent = {
                                IconButton(onClick = { onRemoveFolder(folder) }) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove")
                                }
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onDismiss()
                onBrowseNativePicker()
            }) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Browse Folder...")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
