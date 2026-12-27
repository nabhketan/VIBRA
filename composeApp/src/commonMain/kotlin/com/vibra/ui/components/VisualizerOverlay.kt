package com.vibra.ui.components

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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.vibra.shared.domain.model.Song
import com.vibra.shared.visualizer.AudioVisualizer
import com.vibra.shared.visualizer.VisualizerFrame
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

    // Smooth 60fps phase driver that freezes smoothly on pause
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
            OfficialAudioVisualizerCanvas(
                frame = frame,
                animTime = animTime,
                lowPower = lowPower,
                modifier = Modifier.fillMaxSize()
            )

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
    var animTime by remember(song.id) { mutableStateOf(0f) }

    LaunchedEffect(Unit) {
        if (audioVisualizer.requiresPermission) {
            onRequestAudioPermission?.invoke()
        }
        audioVisualizer.setEnabled(true)
    }

    LaunchedEffect(isPlaying, song.id) {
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

        // 1. Perspective Grid Floor
        val horizonY = h * 0.76f
        val gridLines = if (lowPower) 6 else 10
        for (i in 0..gridLines) {
            val t = i.toFloat() / gridLines
            val y = horizonY + t * t * (h - horizonY)
            drawLine(
                color = cyan.copy(alpha = 0.14f + t * 0.12f),
                start = Offset(0f, y),
                end = Offset(w, y),
                strokeWidth = 1.5f
            )
        }
        val cols = 12
        for (c in -cols..cols) {
            val xTop = w / 2f + c * (w / 26f)
            val xBot = w / 2f + c * (w / 6f)
            drawLine(
                color = purple.copy(alpha = 0.14f),
                start = Offset(xTop, horizonY),
                end = Offset(xBot, h),
                strokeWidth = 1.2f
            )
        }

        // 2. Bottom Flowing Multi-Sine Waves
        val waveCount = if (lowPower) 4 else 7
        for (l in 0 until waveCount) {
            val path = Path()
            val phase = animTime * (1.8f + l * 0.25f) + l * 0.6f
            val amp = h * (0.04f + bass * 0.06f + l * 0.008f)
            val baseY = h * 0.73f
            for (step in 0..64) {
                val t = step / 64f
                val x = t * w
                val y = baseY + sin(t * 4.5 * PI + phase).toFloat() * amp
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(listOf(cyan.copy(alpha = 0.35f), purple.copy(alpha = 0.45f), pink.copy(alpha = 0.35f))),
                style = Stroke(width = 2.2f, cap = StrokeCap.Round)
            )
        }

        // 3. Left & Right Side Horizontal Waveforms
        val sideBars = 20
        val sideStartY = center.y
        for (i in 0 until sideBars) {
            val t = i.toFloat() / sideBars
            val mag = mags.getOrElse(i % mags.size) { 0f }
            val barH = (8f + mag * h * 0.18f)
            val xLeft = w * 0.05f + t * (w * 0.23f)
            val xRight = w * 0.95f - t * (w * 0.23f)
            drawLine(
                color = cyan.copy(alpha = 0.55f + mag * 0.4f),
                start = Offset(xLeft, sideStartY - barH / 2f),
                end = Offset(xLeft, sideStartY + barH / 2f),
                strokeWidth = 4f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = if (i % 2 == 0) pink else orange,
                start = Offset(xRight, sideStartY - barH / 2f),
                end = Offset(xRight, sideStartY + barH / 2f),
                strokeWidth = 4f,
                cap = StrokeCap.Round
            )
        }

        // 4. Outer Circular Spectrum Ring (Cyan -> Purple -> Pink -> Orange)
        val baseRadius = minOf(w, h) * 0.19f * (1f + bass * 0.16f)
        val maxBarLen = minOf(w, h) * 0.16f
        val ringBars = if (lowPower) 48 else 72
        val palette = listOf(cyan, purple, pink, orange)

        for (i in 0 until ringBars) {
            val angle = (2.0 * PI * i / ringBars) + animTime * 0.25
            val mag = mags[i % mags.size].coerceIn(0.06f, 1f)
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
                strokeWidth = 5f,
                cap = StrokeCap.Round
            )
        }

        // 5. Inner Wavy / Pulsing Rings
        val innerR = baseRadius * (0.68f + mid * 0.14f)
        val wavyPath = Path()
        val points = 72
        for (i in 0..points) {
            val angle = 2.0 * PI * i / points
            val ripple = sin(angle * 10.0 + animTime * 4.5).toFloat() * (6f + bass * 18f)
            val r = innerR + ripple
            val x = center.x + (cos(angle) * r).toFloat()
            val y = center.y + (sin(angle) * r).toFloat()
            if (i == 0) wavyPath.moveTo(x, y) else wavyPath.lineTo(x, y)
        }
        wavyPath.close()
        drawPath(
            path = wavyPath,
            brush = Brush.sweepGradient(listOf(cyan, purple, pink, orange, cyan), center = center),
            style = Stroke(width = 3.5f)
        )
        drawCircle(
            color = cyan.copy(alpha = 0.45f),
            radius = baseRadius * 0.92f,
            center = center,
            style = Stroke(width = 2f)
        )

        // 6. Particle Bursts
        val particleCount = if (lowPower) 14 else 28
        for (p in 0 until particleCount) {
            val angle = p * 2.399963 + animTime * (0.4f + (p % 3) * 0.2f)
            val dist = baseRadius * 1.15f + ((p * 17f + animTime * 60f) % (minOf(w, h) * 0.25f)) * (0.5f + treble)
            val pos = Offset(
                center.x + (cos(angle) * dist).toFloat(),
                center.y + (sin(angle) * dist).toFloat()
            )
            val pColor = palette[p % palette.size]
            drawCircle(color = pColor.copy(alpha = 0.7f), radius = 2.5f + bass * 3f, center = pos)
        }
    }
}
