package com.vibra.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vibra.ui.theme.LocalVibraPalette
import kotlin.math.PI
import kotlin.math.sin

object VibraColors {
    val Bg: Color @Composable get() = LocalVibraPalette.current.bg
    val Sidebar: Color @Composable get() = LocalVibraPalette.current.sidebar
    val Card: Color @Composable get() = LocalVibraPalette.current.card
    val CardActive: Color @Composable get() = LocalVibraPalette.current.cardActive
    val Border: Color @Composable get() = LocalVibraPalette.current.border
    val TextPrimary: Color @Composable get() = LocalVibraPalette.current.textPrimary
    val TextSecondary: Color @Composable get() = LocalVibraPalette.current.textSecondary
    val Accent: Color @Composable get() = LocalVibraPalette.current.accent

    val GradientStart = Color(0xFF42A4F0)
    val GradientEnd = Color(0xFF995BE4)
    val GlowStart = Color(0xFF4DD0E1)
    val GlowEnd = Color(0xFFA66BE8)

    val GenreElectronic = Color(0xFF3B9CF0)
    val GenreIndie = Color(0xFF8B4FE8)
    val GenreLofi = Color(0xFF3DD6C0)
    val GenreAmbient = Color(0xFFFF6352)
    val GenreOther = Color(0xFFFFA73A)

    val BgDeep: Color @Composable get() = Bg
    val CardSurface: Color @Composable get() = Card
    val CardSurfaceElevated: Color @Composable get() = CardActive
    val CardBorder: Color @Composable get() = Border
    val NeonCyan = GradientStart
    val NeonPurple = GradientEnd
    val NeonPink = Color(0xFFEC4899)
    val NeonTeal = GenreLofi
    val NeonAmber = GenreOther

    val NeonGradient = Brush.horizontalGradient(listOf(GradientStart, GradientEnd))
    val GlowGradient = Brush.horizontalGradient(listOf(GlowStart, GlowEnd))
    val NeonGradientVertical = Brush.verticalGradient(listOf(GradientStart, GradientEnd))
    val DefaultCoverGradient = Brush.linearGradient(listOf(Color(0xFF172542), Color(0xFF3A2363)))
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    glowBorder: Boolean = false,
    backgroundColor: Color = VibraColors.Card,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val border = if (glowBorder) {
        BorderStroke(1.5.dp, VibraColors.GlowGradient)
    } else {
        BorderStroke(1.dp, VibraColors.Border)
    }
    val glowModifier = if (glowBorder) {
        Modifier.shadow(
            elevation = 12.dp,
            shape = shape,
            ambientColor = VibraColors.GlowStart.copy(alpha = 0.30f),
            spotColor = VibraColors.GlowEnd.copy(alpha = 0.30f)
        )
    } else {
        Modifier
    }

    Surface(
        modifier = modifier
            .then(glowModifier)
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = backgroundColor,
        border = border
    ) {
        Column(content = content)
    }
}

@Composable
fun DefaultVibraArtwork(
    artworkUri: String?,
    contentDescription: String,
    size: Dp,
    cornerRadius: Dp = 10.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(VibraColors.DefaultCoverGradient),
        contentAlignment = Alignment.Center
    ) {
        if (!artworkUri.isNullOrBlank()) {
            AsyncImage(
                model = artworkUri,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            SidebarWaveformLogo(modifier = Modifier.size(size * 0.48f, size * 0.36f))
        }
    }
}

@Composable
fun GradientPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(VibraColors.NeonGradient)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun VibraFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .then(
                if (selected) {
                    Modifier.background(VibraColors.NeonGradient)
                } else {
                    Modifier
                        .background(VibraColors.Card)
                        .border(1.dp, VibraColors.Border, RoundedCornerShape(999.dp))
                }
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else VibraColors.TextSecondary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    actionText: String = "See All",
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = VibraColors.TextPrimary
        )
        if (onActionClick != null) {
            Text(
                text = actionText,
                style = MaterialTheme.typography.labelLarge,
                color = VibraColors.Accent,
                modifier = Modifier.clickable(onClick = onActionClick)
            )
        }
    }
}

@Composable
fun ToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            androidx.compose.material3.Icon(icon, contentDescription = null, tint = VibraColors.TextSecondary, modifier = Modifier.size(20.dp))
            Text(title, style = MaterialTheme.typography.bodyMedium, color = VibraColors.TextPrimary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = VibraColors.Accent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFF33414D),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
fun MiniWaveformGraphic(
    active: Boolean,
    primary: Color = VibraColors.GradientEnd,
    secondary: Color = VibraColors.Accent,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.clipToBounds()) {
        val barCount = 22
        val step = (size.width / barCount).coerceAtLeast(1f)
        val gap = (step * 0.42f).coerceIn(1f, 3f)
        val barW = (step - gap).coerceAtLeast(1f)
        val totalW = barCount * barW + (barCount - 1) * gap
        val startX = ((size.width - totalW) / 2f).coerceAtLeast(0f)
        val heights = floatArrayOf(
            0.25f, 0.45f, 0.35f, 0.7f, 0.95f, 0.6f, 0.85f, 0.4f, 0.65f, 0.9f, 0.5f,
            0.75f, 0.35f, 0.8f, 0.55f, 0.4f, 0.7f, 0.9f, 0.45f, 0.6f, 0.3f, 0.2f
        )
        for (i in 0 until barCount) {
            val h = heights[i] * size.height
            val x = startX + i * (barW + gap)
            val y = (size.height - h) / 2f
            val color = when {
                !active -> Color(0xFF3E4C59)
                i < barCount / 2 -> secondary
                else -> primary
            }
            drawLine(
                color = color,
                start = Offset(x + barW / 2f, y),
                end = Offset(x + barW / 2f, y + h),
                strokeWidth = barW,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun FlowingNeonWaveCanvas(
    primary: Color = VibraColors.GlowStart,
    secondary: Color = VibraColors.GlowEnd,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val lines = 8
        for (l in 0 until lines) {
            val path = Path()
            val phase = l * 0.42f
            val amp = h * (0.18f + l * 0.024f)
            val baseY = h * 0.52f
            for (xStep in 0..48) {
                val t = xStep / 48f
                val x = t * w
                val y = baseY + sin(t * 2.4 * PI + phase).toFloat() * amp * sin(t * PI).toFloat()
                if (xStep == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(
                path = path,
                brush = Brush.horizontalGradient(
                    listOf(
                        primary.copy(alpha = 0.22f + l * 0.08f),
                        secondary.copy(alpha = 0.25f + l * 0.08f)
                    )
                ),
                style = Stroke(width = 2.2f, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
fun SidebarWaveformLogo(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val heights = floatArrayOf(0.35f, 0.65f, 0.95f, 0.55f, 0.85f, 0.45f, 0.70f, 0.35f)
        val count = heights.size
        val gap = 3.5f
        val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
        for (i in 0 until count) {
            val h = heights[i] * size.height
            val x = i * (barW + gap)
            val y = (size.height - h) / 2f
            drawLine(
                brush = Brush.verticalGradient(listOf(VibraColors.GlowStart, VibraColors.GlowEnd)),
                start = Offset(x + barW / 2f, y),
                end = Offset(x + barW / 2f, y + h),
                strokeWidth = barW,
                cap = StrokeCap.Round
            )
        }
    }
}
