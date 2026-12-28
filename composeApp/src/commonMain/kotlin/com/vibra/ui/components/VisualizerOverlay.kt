package com.vibra.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vibra.shared.domain.model.Song
import com.vibra.shared.visualizer.AudioVisualizer
import com.vibra.shared.visualizer.VisualizerFrame
import org.jetbrains.compose.resources.painterResource
import vibra.composeapp.generated.resources.Res
import vibra.composeapp.generated.resources.visualizer_bg
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun VisualizerOverlay(
    song: Song,
    isPlaying: Boolean,
    audioVisualizer: AudioVisualizer,
    onRequestAudioPermission: (() -> Unit)? = null,
    onClose: () -> Unit
) {
    val frame by audioVisualizer.frame.collectAsState()
    var lowPower by remember { mutableStateOf(false) }
    var animTime by remember { mutableStateOf(0f) }

    LaunchedEffect(Unit) {
        if (audioVisualizer.requiresPermission) {
            onRequestAudioPermission?.invoke()
        }
        audioVisualizer.setEnabled(true)
    }

    LaunchedEffect(isPlaying) {
        var lastNanos = 0L
        while (isPlaying) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    animTime += dt
                }
                lastNanos = nanos
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { audioVisualizer.setEnabled(false) }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF070A12)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 1. Base Reference Background Asset for 100% Pixel-Accurate Static Fidelity
            Image(
                painter = painterResource(Res.drawable.visualizer_bg),
                contentDescription = "Reference Background",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            // 2. Real-Time Audio-Responsive Overlay Layers
            OfficialAudioVisualizerCanvas(
                frame = frame,
                animTime = animTime,
                lowPower = lowPower,
                modifier = Modifier.fillMaxSize()
            )

            // 3. Top Action Bar & Song Details
            Row(
                modifier = Modifier.fillMaxWidth().padding(20.dp).align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close Visualizer", tint = Color.White)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1)
                    Text(song.artistName, style = MaterialTheme.typography.labelMedium, color = Color(0xFF8E99A6))
                }
                FilterChip(
                    selected = lowPower,
                    onClick = {
                        lowPower = !lowPower
                        audioVisualizer.setLowPowerMode(lowPower)
                    },
                    label = { Text("Low Power") }
                )
            }
        }
    }
}

@Composable
fun EmbeddedAudioVisualizer(
    song: Song,
    isPlaying: Boolean,
    audioVisualizer: AudioVisualizer,
    onRequestAudioPermission: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val frame by audioVisualizer.frame.collectAsState()
    var animTime by remember { mutableStateOf(0f) }

    LaunchedEffect(Unit) {
        if (audioVisualizer.requiresPermission) {
            onRequestAudioPermission?.invoke()
        }
        audioVisualizer.setEnabled(true)
    }

    LaunchedEffect(isPlaying) {
        var lastNanos = 0L
        while (isPlaying) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    animTime += dt
                }
                lastNanos = nanos
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose { audioVisualizer.setEnabled(false) }
    }

    Box(modifier = modifier.background(Color(0xFF070A12))) {
        Image(
            painter = painterResource(Res.drawable.visualizer_bg),
            contentDescription = "Audio Visualizer Background",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
        OfficialAudioVisualizerCanvas(
            frame = frame,
            animTime = animTime,
            lowPower = false,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun OfficialAudioVisualizerCanvas(
    frame: VisualizerFrame,
    animTime: Float,
    lowPower: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val center = Offset(w / 2f, h * 0.46f)
        val mags = frame.magnitudes
        val bass = frame.bassLevel
        val mid = frame.midLevel
        val treble = frame.trebleLevel

        val cyan = Color(0xFF38BDF8)
        val purple = Color(0xFF995BE4)
        val pink = Color(0xFFEC4899)
        val orange = Color(0xFFFF8A3D)

        // 1. Bottom Flowing Multi-Sine Waves aligned with reference background curves
        val waveCount = if (lowPower) 3 else 5
        for (l in 0 until waveCount) {
            val path = Path()
            val phase = animTime * (1.5f + l * 0.2f) + l * 0.8f
            val amp = h * (0.035f + bass * 0.055f + l * 0.006f)
            val baseY = h * 0.72f + l * 0.02f
            for (step in 0..64) {
                val t = step / 64f
                val x = t * w
                val y = baseY + sin(t * 4.0 * PI + phase).toFloat() * amp
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(listOf(cyan.copy(alpha = 0.4f), purple.copy(alpha = 0.55f), pink.copy(alpha = 0.4f))),
                style = Stroke(width = 2.4f, cap = StrokeCap.Round)
            )
        }

        // 2. Left & Right Side Horizontal Spectrum Bars
        val sideBars = 18
        val sideStartY = center.y
        for (i in 0 until sideBars) {
            val t = i.toFloat() / sideBars
            val mag = mags.getOrElse(i % mags.size) { 0f }
            val barH = (6f + mag * h * 0.15f)
            val xLeft = w * 0.06f + t * (w * 0.22f)
            val xRight = w * 0.94f - t * (w * 0.22f)
            drawLine(
                color = cyan.copy(alpha = 0.6f + mag * 0.4f),
                start = Offset(xLeft, sideStartY - barH / 2f),
                end = Offset(xLeft, sideStartY + barH / 2f),
                strokeWidth = 3.5f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = if (i % 2 == 0) pink else orange,
                start = Offset(xRight, sideStartY - barH / 2f),
                end = Offset(xRight, sideStartY + barH / 2f),
                strokeWidth = 3.5f,
                cap = StrokeCap.Round
            )
        }

        // 3. Outer Circular Spectrum Ring perfectly matched to reference HUD
        val baseRadius = minOf(w, h) * 0.22f * (1f + bass * 0.12f)
        val maxBarLen = minOf(w, h) * 0.14f
        val ringBars = if (lowPower) 48 else 72
        val palette = listOf(cyan, purple, pink, orange)

        for (i in 0 until ringBars) {
            val angle = (2.0 * PI * i / ringBars) + animTime * 0.15
            val mag = mags[i % mags.size].coerceIn(0.08f, 1f)
            val len = mag * maxBarLen
            val pStart = Offset(
                center.x + (cos(angle) * baseRadius).toFloat(),
                center.y + (sin(angle) * baseRadius).toFloat()
            )
            val pEnd = Offset(
                center.x + (cos(angle) * (baseRadius + len)).toFloat(),
                center.y + (sin(angle) * (baseRadius + len)).toFloat()
            )
            val colorIdx = ((i.toFloat() / ringBars) * palette.size).toInt().coerceIn(0, palette.lastIndex)
            drawLine(
                color = palette[colorIdx],
                start = pStart,
                end = pEnd,
                strokeWidth = 4.5f,
                cap = StrokeCap.Round
            )
        }

        // 4. Inner Wavy / Pulsing Rings
        val innerR = baseRadius * (0.65f + mid * 0.12f)
        val wavyPath = Path()
        val points = 72
        for (i in 0..points) {
            val angle = 2.0 * PI * i / points
            val ripple = sin(angle * 8.0 + animTime * 4.0).toFloat() * (5f + bass * 15f)
            val r = innerR + ripple
            val x = center.x + (cos(angle) * r).toFloat()
            val y = center.y + (sin(angle) * r).toFloat()
            if (i == 0) wavyPath.moveTo(x, y) else wavyPath.lineTo(x, y)
        }
        wavyPath.close()
        drawPath(
            path = wavyPath,
            brush = Brush.sweepGradient(listOf(cyan, purple, pink, orange, cyan), center = center),
            style = Stroke(width = 3f)
        )

        // 5. Particle Bursts / Glowing Sparkles
        val particleCount = if (lowPower) 10 else 22
        for (p in 0 until particleCount) {
            val angle = p * 2.85 + animTime * (0.3f + (p % 3) * 0.15f)
            val dist = baseRadius * 1.25f + ((p * 23f + animTime * 50f) % (minOf(w, h) * 0.2f)) * (0.4f + treble)
            val pos = Offset(
                center.x + (cos(angle) * dist).toFloat(),
                center.y + (sin(angle) * dist).toFloat()
            )
            val pColor = palette[p % palette.size]
            drawCircle(color = pColor.copy(alpha = 0.8f), radius = 2f + bass * 2.5f, center = pos)
        }
    }
}
