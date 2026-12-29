package com.vibra

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import coil3.compose.AsyncImage
import com.vibra.shared.di.commonModule
import com.vibra.shared.di.platformModule
import com.vibra.shared.domain.interfaces.AudioPlayer
import com.vibra.shared.domain.interfaces.WidgetController
import com.vibra.shared.widget.WindowsWidgetController
import com.vibra.ui.VibraApp
import com.vibra.ui.theme.parseHexColor
import kotlinx.coroutines.launch
import org.koin.core.context.startKoin
import org.koin.java.KoinJavaComponent.getKoin
import javax.swing.JFileChooser

fun main() {
    startKoin {
        modules(commonModule, platformModule())
    }

    val audioPlayer: AudioPlayer = getKoin().get()
    val widgetController = getKoin().get<WidgetController>() as WindowsWidgetController

    application {
        val miniVisible by widgetController.miniPlayerVisible.collectAsState()
        val widgetState by widgetController.widgetState.collectAsState()
        val playbackState by audioPlayer.playbackState.collectAsState()
        val scope = rememberCoroutineScope()

        var miniExpanded by remember { mutableStateOf(false) }
        var miniAlwaysOnTop by remember { mutableStateOf(true) }
        var miniOpacity by remember { mutableStateOf(0.95f) }

        val appIconPainter = remember {
            runCatching {
                val stream = Thread.currentThread().contextClassLoader.getResourceAsStream("vibra_icon_256.png")
                stream?.use {
                    val img = javax.imageio.ImageIO.read(it)
                    BitmapPainter(img.toComposeImageBitmap())
                }
            }.getOrNull()
        }

        Tray(
            icon = appIconPainter ?: ColorPainter(parseHexColor(widgetState.accentColorHex)),
            tooltip = "VIBRA: ${widgetState.songTitle}",
            menu = {
                Item(
                    text = if (widgetState.isPlaying) "Pause" else "Play",
                    onClick = { scope.launch { audioPlayer.togglePlayPause() } }
                )
                Item(
                    text = "Next Track",
                    onClick = { scope.launch { audioPlayer.skipToNext() } }
                )
                Item(
                    text = "Previous Track",
                    onClick = { scope.launch { audioPlayer.skipToPrevious() } }
                )
                Separator()
                Item(
                    text = if (miniVisible) "Hide Mini-Player" else "Show Mini-Player",
                    onClick = {
                        if (miniVisible) widgetController.hideMiniPlayer()
                        else scope.launch { widgetController.requestWidgetPinOrShow() }
                    }
                )
                Separator()
                Item(
                    text = "Exit VIBRA",
                    onClick = ::exitApplication
                )
            }
        )

        Window(
            onCloseRequest = ::exitApplication,
            title = "VIBRA — Personal Music Ecosystem",
            icon = appIconPainter,
            state = rememberWindowState(width = 1280.dp, height = 820.dp)
        ) {
            VibraApp(
                onPickFolder = { onSelected ->
                    val chooser = JFileChooser().apply {
                        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                        dialogTitle = "Select Music Folder"
                    }
                    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        chooser.selectedFile?.absolutePath?.let(onSelected)
                    }
                },
                onPickImage = { onSelected ->
                    val chooser = JFileChooser().apply {
                        fileSelectionMode = JFileChooser.FILES_ONLY
                        dialogTitle = "Select Cover Artwork Image"
                        fileFilter = javax.swing.filechooser.FileNameExtensionFilter(
                            "Images (PNG, JPG, JPEG, WEBP, BMP)",
                            "png", "jpg", "jpeg", "webp", "bmp"
                        )
                    }
                    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        val selected = chooser.selectedFile
                        if (selected != null && selected.isFile) {
                            val persistedUri = runCatching {
                                val dir = java.io.File(System.getProperty("user.home"), ".vibra/artwork")
                                if (!dir.exists()) dir.mkdirs()
                                val ext = selected.extension.lowercase().takeIf { it in setOf("png", "jpg", "jpeg", "webp", "bmp") } ?: "jpg"
                                val digest = java.security.MessageDigest.getInstance("SHA-256")
                                    .digest("${selected.absolutePath}_${System.currentTimeMillis()}".toByteArray(Charsets.UTF_8))
                                    .joinToString("") { "%02x".format(it) }
                                    .take(24)
                                val dest = java.io.File(dir, "cover_$digest.$ext")
                                selected.copyTo(dest, overwrite = true)
                                dest.toURI().toString()
                            }.getOrDefault(selected.toURI().toString())
                            onSelected(persistedUri)
                        }
                    }
                },
                onPickAudioFile = { onSelected ->
                    val chooser = JFileChooser().apply {
                        fileSelectionMode = JFileChooser.FILES_ONLY
                        dialogTitle = "Select Audio File to Upload"
                        fileFilter = javax.swing.filechooser.FileNameExtensionFilter(
                            "Audio (MP3, FLAC, WAV, M4A, AAC, OGG, OPUS)",
                            "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus"
                        )
                    }
                    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        chooser.selectedFile?.absolutePath?.let(onSelected)
                    }
                }
            )
        }

        if (miniVisible) {
            val windowState = rememberWindowState(
                width = if (miniExpanded) 440.dp else 380.dp,
                height = if (miniExpanded) 232.dp else 136.dp
            )
            LaunchedEffect(miniExpanded) {
                windowState.size = androidx.compose.ui.unit.DpSize(
                    width = if (miniExpanded) 440.dp else 380.dp,
                    height = if (miniExpanded) 232.dp else 136.dp
                )
            }

            Window(
                onCloseRequest = { widgetController.hideMiniPlayer() },
                title = "VIBRA Mini-Player",
                state = windowState,
                alwaysOnTop = miniAlwaysOnTop,
                undecorated = true,
                transparent = true,
                resizable = true
            ) {
                val accent = parseHexColor(widgetState.accentColorHex)
                val bg = parseHexColor(widgetState.backgroundColorHex, Color(0xFF14141C)).copy(alpha = miniOpacity)

                WindowDraggableArea {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = RoundedCornerShape(18.dp),
                        color = bg,
                        tonalElevation = 8.dp
                    ) {
                        Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(accent.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (widgetState.artworkUri != null) {
                                        AsyncImage(
                                            model = widgetState.artworkUri,
                                            contentDescription = widgetState.songTitle,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = accent)
                                    }
                                }

                                Spacer(Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        widgetState.songTitle,
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        widgetState.artistName,
                                        color = Color(0xFFA0A0B2),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = { scope.launch { audioPlayer.skipToPrevious() } },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Prev", tint = Color.White)
                                        }
                                        FilledIconButton(
                                            onClick = { scope.launch { audioPlayer.togglePlayPause() } },
                                            modifier = Modifier.size(34.dp),
                                            shape = CircleShape,
                                            colors = IconButtonDefaults.filledIconButtonColors(containerColor = accent)
                                        ) {
                                            Icon(
                                                if (widgetState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                contentDescription = "Play/Pause",
                                                tint = Color.White
                                            )
                                        }
                                        IconButton(
                                            onClick = { scope.launch { audioPlayer.skipToNext() } },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White)
                                        }
                                    }
                                }

                                Column(horizontalAlignment = Alignment.End) {
                                    Row {
                                        IconButton(
                                            onClick = { miniAlwaysOnTop = !miniAlwaysOnTop },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.PushPin,
                                                contentDescription = "Pin",
                                                tint = if (miniAlwaysOnTop) accent else Color(0xFFA0A0B2),
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { miniExpanded = !miniExpanded },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                if (miniExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                                contentDescription = "Expand",
                                                tint = Color(0xFFA0A0B2),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { windowState.isMinimized = true },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(Icons.Rounded.Minimize, contentDescription = "Minimize", tint = Color(0xFFA0A0B2), modifier = Modifier.size(15.dp))
                                        }
                                        IconButton(
                                            onClick = { widgetController.hideMiniPlayer() },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color(0xFFA0A0B2), modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                            }

                            if (miniExpanded) {
                                Spacer(Modifier.height(8.dp))
                                Slider(
                                    value = if (playbackState.durationMs > 0) {
                                        playbackState.positionMs.toFloat() / playbackState.durationMs
                                    } else 0f,
                                    onValueChange = { frac ->
                                        if (playbackState.durationMs > 0) {
                                            scope.launch { audioPlayer.seekTo((frac * playbackState.durationMs).toLong()) }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(20.dp)
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Vol", tint = Color.White, modifier = Modifier.size(16.dp))
                                    Slider(
                                        value = playbackState.volume,
                                        onValueChange = { audioPlayer.setVolume(it) },
                                        modifier = Modifier.weight(1f).height(20.dp)
                                    )
                                    Text("Opacity", color = Color(0xFFA0A0B2), style = MaterialTheme.typography.labelSmall)
                                    Slider(
                                        value = miniOpacity,
                                        onValueChange = { miniOpacity = it },
                                        valueRange = 0.55f..1.0f,
                                        modifier = Modifier.width(80.dp).height(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
