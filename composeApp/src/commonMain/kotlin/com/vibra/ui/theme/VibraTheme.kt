package com.vibra.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.vibra.shared.domain.model.ThemeMode
import com.vibra.shared.domain.model.ThemePreset

@Immutable
data class VibraPalette(
    val bg: Color,
    val sidebar: Color,
    val card: Color,
    val cardActive: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val isDark: Boolean
)

val DarkVibraPalette = VibraPalette(
    bg = Color(0xFF10151B),
    sidebar = Color(0xFF1A242B),
    card = Color(0xFF19222A),
    cardActive = Color(0xFF222C34),
    border = Color(0xFF2F3E44),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFFB0B8C4),
    accent = Color(0xFF4E95FB),
    isDark = true
)

val LightVibraPalette = VibraPalette(
    bg = Color(0xFFF5F7FA),
    sidebar = Color(0xFFFFFFFF),
    card = Color(0xFFFFFFFF),
    cardActive = Color(0xFFE8EEF5),
    border = Color(0xFFDDE3EA),
    textPrimary = Color(0xFF10151B),
    textSecondary = Color(0xFF5A6675),
    accent = Color(0xFF4E95FB),
    isDark = false
)

val LocalVibraPalette = staticCompositionLocalOf { DarkVibraPalette }

fun parseHexColor(hex: String, fallback: Color = Color(0xFF4E95FB)): Color {
    return runCatching {
        val cleaned = hex.removePrefix("#")
        val value = cleaned.toLong(16)
        when (cleaned.length) {
            6 -> Color(0xFF000000 or value)
            8 -> Color(value)
            else -> fallback
        }
    }.getOrDefault(fallback)
}

@Composable
fun VibraTheme(
    preset: ThemePreset,
    content: @Composable () -> Unit
) {
    val isLight = preset.mode == ThemeMode.LIGHT
    val basePalette = if (isLight) LightVibraPalette else DarkVibraPalette

    val bg by animateColorAsState(basePalette.bg, animationSpec = tween(250))
    val sidebar by animateColorAsState(basePalette.sidebar, animationSpec = tween(250))
    val card by animateColorAsState(basePalette.card, animationSpec = tween(250))
    val cardActive by animateColorAsState(basePalette.cardActive, animationSpec = tween(250))
    val border by animateColorAsState(basePalette.border, animationSpec = tween(250))
    val textPrimary by animateColorAsState(basePalette.textPrimary, animationSpec = tween(250))
    val textSecondary by animateColorAsState(basePalette.textSecondary, animationSpec = tween(250))

    val animatedPalette = VibraPalette(
        bg = bg,
        sidebar = sidebar,
        card = card,
        cardActive = cardActive,
        border = border,
        textPrimary = textPrimary,
        textSecondary = textSecondary,
        accent = basePalette.accent,
        isDark = !isLight
    )

    val colorScheme = if (isLight) {
        lightColorScheme(
            primary = animatedPalette.accent,
            secondary = Color(0xFF995BE4),
            onPrimary = Color.White,
            background = bg,
            onBackground = textPrimary,
            surface = card,
            onSurface = textPrimary,
            surfaceVariant = cardActive,
            onSurfaceVariant = textSecondary,
            outline = border
        )
    } else {
        darkColorScheme(
            primary = animatedPalette.accent,
            secondary = Color(0xFF995BE4),
            onPrimary = Color.White,
            background = bg,
            onBackground = textPrimary,
            surface = card,
            onSurface = textPrimary,
            surfaceVariant = cardActive,
            onSurfaceVariant = textSecondary,
            outline = border
        )
    }

    val typography = Typography(
        headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
        bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 15.sp, fontWeight = FontWeight.Normal),
        labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, fontWeight = FontWeight.Medium),
        labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 13.sp, fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 11.sp, fontWeight = FontWeight.Normal)
    )

    CompositionLocalProvider(
        LocalVibraPalette provides animatedPalette,
        LocalContentColor provides textPrimary
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
