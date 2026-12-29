package com.vibra.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.domain.interfaces.WidgetController
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.ThemeMode
import com.vibra.shared.domain.model.ThemePreset
import com.vibra.shared.wireless.WirelessPhoneManager
import com.vibra.ui.components.GlassCard
import com.vibra.ui.components.ToggleRow
import com.vibra.ui.components.VibraColors
import com.vibra.ui.components.WirelessPhoneServerCard
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.jetbrains.compose.resources.painterResource
import vibra.composeapp.generated.resources.Res
import vibra.composeapp.generated.resources.vibra_logo

@Composable
fun SettingsScreen(
    activePreset: ThemePreset,
    allSongs: List<Song>,
    favorites: List<Song>,
    eqBandsDb: List<Float>,
    crossfadeMs: Int,
    gaplessEnabled: Boolean,
    normalizationEnabled: Boolean,
    audioBoosterEnabled: Boolean,
    audioBoosterPercent: Int,
    onApplyEqBands: (List<Float>) -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    onGaplessChange: (Boolean) -> Unit,
    onNormalizationChange: (Boolean) -> Unit,
    onAudioBoosterEnabledChange: (Boolean) -> Unit,
    onAudioBoosterPercentChange: (Int) -> Unit,
    onRequestOverlayPermission: (() -> Unit)? = null,
    themeRepository: ThemeRepository,
    widgetController: WidgetController,
    onScanLibrary: () -> Unit,
    onAddFolder: () -> Unit,
    onPickUploadFile: (((String) -> Unit) -> Unit)? = null,
    onPickUploadFolder: (((String) -> Unit) -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val wirelessManager: WirelessPhoneManager = koinInject()
    var notificationsEnabled by remember { mutableStateOf(true) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= 840.dp

        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }

            if (isWide) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            AccountProfileCard(allSongs.size, favorites.size)
                            AudioQualityEqCard(
                                eqBandsDb = eqBandsDb,
                                normalizationEnabled = normalizationEnabled,
                                onApplyEqBands = onApplyEqBands,
                                onNormalizationChange = onNormalizationChange
                            )
                            AudioBoosterCard(
                                enabled = audioBoosterEnabled,
                                boostPercent = audioBoosterPercent,
                                onEnabledChange = onAudioBoosterEnabledChange,
                                onBoostPercentChange = onAudioBoosterPercentChange
                            )
                            NotificationsCard(notificationsEnabled) { notificationsEnabled = it }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            PlaybackInterfaceCard(
                                crossfadeMs = crossfadeMs,
                                gaplessEnabled = gaplessEnabled,
                                activePreset = activePreset,
                                onCrossfadeChange = onCrossfadeChange,
                                onGaplessChange = onGaplessChange,
                                onToggleDarkTheme = { isDark ->
                                    val targetId = if (isDark) "midnight_dark" else "clean_light"
                                    scope.launch { themeRepository.setActivePreset(targetId) }
                                }
                            )
                            StorageOfflineCard(
                                songCount = allSongs.size,
                                onScanLibrary = onScanLibrary,
                                onAddFolder = onAddFolder
                            )
                            WirelessPhoneServerCard(
                                manager = wirelessManager,
                                onPickUploadFile = onPickUploadFile,
                                onPickUploadFolder = onPickUploadFolder
                            )
                            ConnectedDevicesCard(
                                onOpenMiniPlayer = { scope.launch { widgetController.requestWidgetPinOrShow() } },
                                onRequestOverlayPermission = onRequestOverlayPermission
                            )
                        }
                    }
                }
            } else {
                item { AccountProfileCard(allSongs.size, favorites.size) }
                item {
                    AudioQualityEqCard(
                        eqBandsDb = eqBandsDb,
                        normalizationEnabled = normalizationEnabled,
                        onApplyEqBands = onApplyEqBands,
                        onNormalizationChange = onNormalizationChange
                    )
                }
                item {
                    AudioBoosterCard(
                        enabled = audioBoosterEnabled,
                        boostPercent = audioBoosterPercent,
                        onEnabledChange = onAudioBoosterEnabledChange,
                        onBoostPercentChange = onAudioBoosterPercentChange
                    )
                }
                item {
                    PlaybackInterfaceCard(
                        crossfadeMs = crossfadeMs,
                        gaplessEnabled = gaplessEnabled,
                        activePreset = activePreset,
                        onCrossfadeChange = onCrossfadeChange,
                        onGaplessChange = onGaplessChange,
                        onToggleDarkTheme = { isDark ->
                            val targetId = if (isDark) "midnight_dark" else "clean_light"
                            scope.launch { themeRepository.setActivePreset(targetId) }
                        }
                    )
                }
                item {
                    StorageOfflineCard(
                        songCount = allSongs.size,
                        onScanLibrary = onScanLibrary,
                        onAddFolder = onAddFolder
                    )
                }
                item {
                    WirelessPhoneServerCard(
                        manager = wirelessManager,
                        onPickUploadFile = onPickUploadFile,
                        onPickUploadFolder = onPickUploadFolder
                    )
                }
                item { NotificationsCard(notificationsEnabled) { notificationsEnabled = it } }
                item {
                    ConnectedDevicesCard(
                        onOpenMiniPlayer = { scope.launch { widgetController.requestWidgetPinOrShow() } },
                        onRequestOverlayPermission = onRequestOverlayPermission
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountProfileCard(totalSongs: Int, favCount: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Account & Profile", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Image(
                    painter = painterResource(Res.drawable.vibra_logo),
                    contentDescription = "VIBRA",
                    modifier = Modifier.size(52.dp).clip(CircleShape)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("VIBRA Listener", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Private Local Library • v1.0.0", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                    Text("$totalSongs tracks • $favCount favorites", style = MaterialTheme.typography.labelSmall, color = VibraColors.Accent)
                }
            }
        }
    }
}

@Composable
private fun AudioQualityEqCard(
    eqBandsDb: List<Float>,
    normalizationEnabled: Boolean,
    onApplyEqBands: (List<Float>) -> Unit,
    onNormalizationChange: (Boolean) -> Unit
) {
    val freqs = listOf("32Hz", "64Hz", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
    var tenBands by remember(eqBandsDb) {
        mutableStateOf(List(10) { idx -> eqBandsDb.getOrElse(idx / 2) { 0f } })
    }

    fun commitTenBands(updated: List<Float>) {
        tenBands = updated
        val mappedFive = List(5) { b -> (updated[b * 2] + updated[b * 2 + 1]) / 2f }
        onApplyEqBands(mappedFive)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Audio Quality", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Streaming quality", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("High Fidelity: 320kbps", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                    }
                    TextButton(onClick = { commitTenBands(List(10) { 0f }) }) {
                        Text("Reset EQ")
                    }
                }

                HorizontalDivider(color = VibraColors.Border)
                Text("10-Band Equalizer (drag or tap)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)

                Row(
                    modifier = Modifier.fillMaxWidth().height(165.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    freqs.forEachIndexed { idx, label ->
                        val valDb = tenBands[idx]
                        val norm = ((valDb + 12f) / 24f).coerceIn(0f, 1f)
                        var trackHeightPx by remember { mutableStateOf(1f) }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxHeight().weight(1f)
                        ) {
                            Text(
                                "${if (valDb > 0) "+" else ""}${valDb.toInt()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (valDb != 0f) VibraColors.Accent else VibraColors.TextSecondary
                            )
                            Spacer(Modifier.height(4.dp))
                            // Large 28dp-wide touch target with vertical drag gesture that prevents parent scroll stealing
                            Box(
                                modifier = Modifier
                                    .width(28.dp)
                                    .weight(1f)
                                    .onSizeChanged { trackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                                    .pointerInput(idx) {
                                        detectTapGestures { offset ->
                                            val frac = 1f - (offset.y / trackHeightPx).coerceIn(0f, 1f)
                                            val newDb = (frac * 24f - 12f).coerceIn(-12f, 12f)
                                            commitTenBands(tenBands.toMutableList().apply { this[idx] = newDb })
                                        }
                                    }
                                    .pointerInput(idx) {
                                        detectVerticalDragGestures { change, _ ->
                                            change.consume()
                                            val frac = 1f - (change.position.y / trackHeightPx).coerceIn(0f, 1f)
                                            val newDb = (frac * 24f - 12f).coerceIn(-12f, 12f)
                                            commitTenBands(tenBands.toMutableList().apply { this[idx] = newDb })
                                        }
                                    },
                                contentAlignment = Alignment.BottomCenter
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(8.dp)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(VibraColors.CardActive)
                                )
                                Box(
                                    modifier = Modifier
                                        .width(8.dp)
                                        .fillMaxHeight(norm.coerceAtLeast(0.06f))
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(VibraColors.NeonGradientVertical)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary)
                        }
                    }
                }

                HorizontalDivider(color = VibraColors.Border)
                ToggleRow(
                    icon = Icons.Rounded.SurroundSound,
                    title = "Audio Normalization",
                    checked = normalizationEnabled,
                    onCheckedChange = onNormalizationChange
                )
            }
        }
    }
}

@Composable
private fun AudioBoosterCard(
    enabled: Boolean,
    boostPercent: Int,
    onEnabledChange: (Boolean) -> Unit,
    onBoostPercentChange: (Int) -> Unit
) {
    val activePercent = if (enabled) boostPercent else 100
    val isHighBoost = activePercent > 150
    val readoutColor = when {
        isHighBoost -> Color(0xFFFF6352)
        activePercent > 100 -> VibraColors.Accent
        else -> VibraColors.TextSecondary
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Audio Booster", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ToggleRow(
                    icon = Icons.Rounded.VolumeUp,
                    title = "Enable Audio Booster",
                    checked = enabled,
                    onCheckedChange = onEnabledChange
                )

                HorizontalDivider(color = VibraColors.Border)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Amplification", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            if (enabled) "Applied immediately to audio output" else "Booster disabled — normal 100% output",
                            style = MaterialTheme.typography.labelSmall,
                            color = VibraColors.TextSecondary
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "$activePercent%",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = readoutColor
                        )
                        TextButton(
                            enabled = boostPercent != 100,
                            onClick = { onBoostPercentChange(100) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Reset")
                        }
                    }
                }

                Slider(
                    value = boostPercent.toFloat().coerceIn(100f, 600f),
                    onValueChange = { onBoostPercentChange(it.toInt().coerceIn(100, 600)) },
                    valueRange = 100f..600f,
                    enabled = enabled
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("100% (Normal)", style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary)
                    Text("350%", style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary)
                    Text("600% (Max)", style = MaterialTheme.typography.labelSmall, color = VibraColors.TextSecondary)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isHighBoost) Color(0x33FF6352) else Color(0x22FFA73A))
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = if (isHighBoost) Color(0xFFFF6352) else Color(0xFFFFA73A),
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        "Warning: High amplification can cause distortion and may damage your hearing or speakers. Soft limiting is applied where supported; Android resets boost to 100% when headphones connect.",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isHighBoost) Color(0xFFFFB4AB) else Color(0xFFFFE0B2)
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationsCard(enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Notifications", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.padding(16.dp)) {
                ToggleRow(
                    icon = Icons.Rounded.NotificationsNone,
                    title = "Notifications",
                    checked = enabled,
                    onCheckedChange = onToggle
                )
            }
        }
    }
}

@Composable
private fun PlaybackInterfaceCard(
    crossfadeMs: Int,
    gaplessEnabled: Boolean,
    activePreset: ThemePreset,
    onCrossfadeChange: (Int) -> Unit,
    onGaplessChange: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit
) {
    val crossfadeEnabled = crossfadeMs >= 1000
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Playback & Interface", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleRow(
                    icon = Icons.Rounded.Shuffle,
                    title = if (crossfadeEnabled) "Crossfade (${crossfadeMs / 1000}s — overrides gapless)" else "Crossfade",
                    checked = crossfadeEnabled,
                    onCheckedChange = { onCrossfadeChange(if (it) 3000 else 0) }
                )
                if (crossfadeEnabled) {
                    Slider(
                        value = (crossfadeMs / 1000f).coerceIn(1f, 12f),
                        onValueChange = { secs -> onCrossfadeChange(secs.toInt().coerceIn(1, 12) * 1000) },
                        valueRange = 1f..12f,
                        steps = 10
                    )
                }
                HorizontalDivider(color = VibraColors.Border)
                ToggleRow(
                    icon = Icons.Rounded.GraphicEq,
                    title = "Gapless Playback",
                    checked = gaplessEnabled,
                    onCheckedChange = onGaplessChange
                )
                HorizontalDivider(color = VibraColors.Border)
                ToggleRow(
                    icon = Icons.Rounded.DarkMode,
                    title = "Dark Theme",
                    checked = activePreset.mode != ThemeMode.LIGHT,
                    onCheckedChange = onToggleDarkTheme
                )
            }
        }
    }
}

@Composable
private fun StorageOfflineCard(
    songCount: Int,
    onScanLibrary: () -> Unit,
    onAddFolder: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Storage & Offline", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Cache & Library", style = MaterialTheme.typography.bodyMedium)
                    Text("$songCount Tracks", color = VibraColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(VibraColors.CardActive)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (songCount > 0) 0.68f else 0.08f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(VibraColors.NeonGradient)
                    )
                }
                HorizontalDivider(color = VibraColors.Border)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onScanLibrary, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = VibraColors.Accent)) {
                        Text("Scan Music")
                    }
                    OutlinedButton(onClick = onAddFolder, modifier = Modifier.weight(1f)) {
                        Text("Add Folder")
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectedDevicesCard(
    onOpenMiniPlayer: () -> Unit,
    onRequestOverlayPermission: (() -> Unit)?
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Connected Devices & Mini-Player", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        GlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenMiniPlayer),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Rounded.Devices, contentDescription = null, tint = VibraColors.TextSecondary)
                        Column {
                            Text("Floating Mini-Player", style = MaterialTheme.typography.bodyMedium)
                            Text("Show floating player window", style = MaterialTheme.typography.labelMedium, color = VibraColors.TextSecondary)
                        }
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = VibraColors.TextSecondary)
                }
                if (onRequestOverlayPermission != null) {
                    HorizontalDivider(color = VibraColors.Border)
                    OutlinedButton(onClick = onRequestOverlayPermission, modifier = Modifier.fillMaxWidth()) {
                        Text("Grant Overlay Permission (Android Floating Mini-Player)")
                    }
                }
            }
        }
    }
}
