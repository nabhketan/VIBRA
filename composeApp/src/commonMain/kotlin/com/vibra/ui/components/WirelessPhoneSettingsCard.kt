package com.vibra.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import com.vibra.shared.wireless.WirelessPhoneManager
import kotlinx.coroutines.launch

@Composable
fun WirelessPhoneServerCard(
    manager: WirelessPhoneManager,
    onPickUploadFile: (((String) -> Unit) -> Unit)? = null,
    onPickUploadFolder: (((String) -> Unit) -> Unit)? = null
) {
    if (!manager.isSupportedOnPlatform) return

    val scope = rememberCoroutineScope()
    val status by manager.status.collectAsState()
    val transfers by manager.transfers.collectAsState()
    val errors by manager.errorLogs.collectAsState()

    var relayUrl by remember(status.relayUrl) { mutableStateOf(status.relayUrl.ifBlank { "https://your-relay.example.com" }) }
    var pairCode by remember { mutableStateOf("") }
    var actionMsg by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Music Storage • Wireless Phone Server", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (status.paired) status.phoneLabel.ifBlank { "Paired Phone" } else "No phone paired",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = VibraColors.TextPrimary
                        )
                        Text(
                            when {
                                !status.paired -> "Connect your Android 7.0+ VIBRA Music Server over the internet"
                                status.online -> "Online • ${status.deviceModel.ifBlank { "Phone" }} • API ${status.androidApi} • Internal Storage"
                                else -> "Offline — waiting for phone connection"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (status.online) VibraColors.GenreLofi else VibraColors.TextSecondary
                        )
                    }
                    Surface(
                        color = if (status.online) Color(0x263DD6C0) else Color(0x22FFA73A),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            if (status.online) "ONLINE" else if (status.paired) "OFFLINE" else "UNPAIRED",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (status.online) VibraColors.GenreLofi else Color(0xFFFFA73A),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                if (!status.paired) {
                    OutlinedTextField(
                        value = relayUrl,
                        onValueChange = { relayUrl = it },
                        label = { Text("Relay Server URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pairCode,
                        onValueChange = { pairCode = it.uppercase().take(8) },
                        label = { Text("8-Character Pairing Code") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        enabled = !isBusy && relayUrl.isNotBlank() && pairCode.length >= 6,
                        onClick = {
                            isBusy = true
                            actionMsg = null
                            scope.launch {
                                val res = manager.pair(relayUrl, pairCode)
                                isBusy = false
                                actionMsg = if (res.isSuccess) "Paired with phone server." else "Pair failed: ${res.exceptionOrNull()?.message}"
                                if (res.isSuccess) pairCode = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = VibraColors.Accent),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isBusy) "Pairing..." else "Connect & Pair Phone")
                    }
                } else {
                    // Storage & Battery Dashboard
                    val totalMb = status.internalTotalBytes / (1024L * 1024L)
                    val freeMb = status.internalFreeBytes / (1024L * 1024L)
                    val usedFrac = if (status.internalTotalBytes > 0L) {
                        (status.internalUsedBytes.toFloat() / status.internalTotalBytes.toFloat()).coerceIn(0f, 1f)
                    } else 0f

                    Text(
                        "Internal Storage: $freeMb MB free / $totalMb MB total" +
                            (if (status.batteryPercent >= 0) " • Battery ${status.batteryPercent}%" else "") +
                            " • ${status.songCount} songs",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (status.lowStorage) Color(0xFFFF6352) else VibraColors.TextSecondary
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(VibraColors.CardActive)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(usedFrac)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (status.lowStorage) Color(0xFFFF6352) else VibraColors.Accent)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            enabled = !isBusy,
                            onClick = {
                                isBusy = true
                                scope.launch {
                                    manager.refreshStatus()
                                    val res = manager.syncLibrary()
                                    isBusy = false
                                    actionMsg = if (res.isSuccess) "Synced ${res.getOrDefault(0)} song(s) from phone." else "Sync failed: ${res.exceptionOrNull()?.message}"
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = VibraColors.Accent)
                        ) { Text("Sync Library", maxLines = 1, softWrap = false) }
                        OutlinedButton(
                            enabled = !isBusy,
                            onClick = {
                                scope.launch {
                                    val res = manager.cleanupPhoneTemp()
                                    actionMsg = if (res.isSuccess) "Cleaned ${res.getOrDefault(0)} temp file(s)." else "Cleanup failed: ${res.exceptionOrNull()?.message}"
                                    manager.refreshStatus()
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("Clean Temp", maxLines = 1, softWrap = false) }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (onPickUploadFile != null) {
                            OutlinedButton(
                                onClick = {
                                    onPickUploadFile { path ->
                                        scope.launch {
                                            val res = manager.uploadFile(path)
                                            actionMsg = if (res.isSuccess) "Upload finished." else "Upload failed: ${res.exceptionOrNull()?.message}"
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Upload Song", maxLines = 1, softWrap = false) }
                        }
                        if (onPickUploadFolder != null) {
                            OutlinedButton(
                                onClick = {
                                    onPickUploadFolder { folder ->
                                        scope.launch {
                                            val res = manager.uploadFolder(folder)
                                            actionMsg = if (res.isSuccess) "Uploaded ${res.getOrDefault(0)} file(s)." else "Folder upload failed: ${res.exceptionOrNull()?.message}"
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Upload Folder", maxLines = 1, softWrap = false) }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { scope.launch { manager.disconnect() } }, modifier = Modifier.weight(1f)) {
                            Text("Disconnect")
                        }
                        TextButton(
                            onClick = { scope.launch { manager.removePairedDevice(); actionMsg = "Removed paired device." } },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Remove Device", color = Color(0xFFFF6352))
                        }
                    }
                }

                if (actionMsg != null) {
                    Text(actionMsg!!, style = MaterialTheme.typography.labelSmall, color = VibraColors.Accent)
                }

                if (transfers.isNotEmpty()) {
                    HorizontalDivider(color = VibraColors.Border)
                    Text("Transfer Queue / History", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    transfers.take(4).forEach { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.filename, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val pct = if (item.totalBytes > 0L) ((item.sentBytes * 100L) / item.totalBytes).toInt() else 0
                                Text("${item.status} • $pct%", style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary)
                            }
                            if (item.status == "UPLOADING") {
                                TextButton(onClick = { manager.pauseTransfer(item.id) }) { Text("Pause") }
                            } else if (item.status == "PAUSED") {
                                TextButton(onClick = { manager.resumeTransfer(item.id) }) { Text("Resume") }
                            }
                            if (item.status == "UPLOADING" || item.status == "PAUSED") {
                                TextButton(onClick = { manager.cancelTransfer(item.id) }) { Text("Cancel", color = Color(0xFFFF6352)) }
                            }
                        }
                    }
                }

                if (errors.isNotEmpty()) {
                    HorizontalDivider(color = VibraColors.Border)
                    Text("Recent Error: ${errors.first()}", style = MaterialTheme.typography.labelSmall, color = Color(0xFFFF6352), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
