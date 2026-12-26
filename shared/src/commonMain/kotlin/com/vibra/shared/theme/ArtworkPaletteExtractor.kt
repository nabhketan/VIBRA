package com.vibra.shared.theme

data class DynamicPalette(
    val dominantArgb: Long,
    val accentArgb: Long,
    val secondaryAccentArgb: Long,
    val darkBackgroundArgb: Long,
    val complementaryBgArgb: Long
)

expect class ArtworkPaletteExtractor {
    suspend fun extractPalette(artworkUri: String?): DynamicPalette?
}

object PaletteColorMath {
    fun computePaletteFromPixels(pixels: IntArray): DynamicPalette? {
        if (pixels.isEmpty()) return null
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L

        var bestVibrantPixel = pixels[0]
        var bestSaturation = -1f

        for (argb in pixels) {
            val a = (argb ushr 24) and 0xFF
            if (a < 128) continue
            val r = (argb ushr 16) and 0xFF
            val g = (argb ushr 8) and 0xFF
            val b = argb and 0xFF

            rSum += r
            gSum += g
            bSum += b
            count++

            val maxC = maxOf(r, g, b)
            val minC = minOf(r, g, b)
            val sat = if (maxC == 0) 0f else (maxC - minC).toFloat() / maxC.toFloat()
            val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            val score = sat * (1f - kotlin.math.abs(lum - 0.55f))
            if (score > bestSaturation) {
                bestSaturation = score
                bestVibrantPixel = argb
            }
        }

        if (count == 0L) return null
        val avgR = (rSum / count).toInt().coerceIn(0, 255)
        val avgG = (gSum / count).toInt().coerceIn(0, 255)
        val avgB = (bSum / count).toInt().coerceIn(0, 255)

        val dominant = (0xFFL shl 24) or (avgR.toLong() shl 16) or (avgG.toLong() shl 8) or avgB.toLong()

        // Darken average color to ~12% brightness for rich dark UI background
        val bgR = (avgR * 0.14f).toInt().coerceIn(8, 36)
        val bgG = (avgG * 0.14f).toInt().coerceIn(8, 36)
        val bgB = (avgB * 0.14f).toInt().coerceIn(12, 42)
        val darkBg = (0xFFL shl 24) or (bgR.toLong() shl 16) or (bgG.toLong() shl 8) or bgB.toLong()

        // Ensure accent has enough luminance to pop on dark surfaces
        var accR = (bestVibrantPixel ushr 16) and 0xFF
        var accG = (bestVibrantPixel ushr 8) and 0xFF
        var accB = bestVibrantPixel and 0xFF
        val accLum = (0.299f * accR + 0.587f * accG + 0.114f * accB) / 255f
        if (accLum < 0.35f) {
            val boost = 1.6f
            accR = (accR * boost + 45).toInt().coerceIn(0, 255)
            accG = (accG * boost + 45).toInt().coerceIn(0, 255)
            accB = (accB * boost + 45).toInt().coerceIn(0, 255)
        }
        val accent = (0xFFL shl 24) or (accR.toLong() shl 16) or (accG.toLong() shl 8) or accB.toLong()

        // Complementary secondary accent (shifted channel balance)
        val secR = ((accB * 0.65f + avgR * 0.35f)).toInt().coerceIn(40, 255)
        val secG = ((accR * 0.45f + avgG * 0.55f)).toInt().coerceIn(40, 255)
        val secB = ((accG * 0.65f + avgB * 0.35f)).toInt().coerceIn(60, 255)
        val secondaryAccent = (0xFFL shl 24) or (secR.toLong() shl 16) or (secG.toLong() shl 8) or secB.toLong()

        val compBgR = (bgR + 10).coerceIn(12, 48)
        val compBgG = (bgG + 8).coerceIn(12, 48)
        val compBgB = (bgB + 16).coerceIn(18, 58)
        val complementaryBg = (0xFFL shl 24) or (compBgR.toLong() shl 16) or (compBgG.toLong() shl 8) or compBgB.toLong()

        return DynamicPalette(
            dominantArgb = dominant,
            accentArgb = accent,
            secondaryAccentArgb = secondaryAccent,
            darkBackgroundArgb = darkBg,
            complementaryBgArgb = complementaryBg
        )
    }
}
