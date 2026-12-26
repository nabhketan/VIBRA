package com.vibra.shared.wallpaper

import com.sun.jna.Native
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.domain.interfaces.WallpaperManager
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.WallpaperChangeFrequency
import com.vibra.shared.domain.model.WallpaperStyle
import com.vibra.shared.theme.ArtworkPaletteExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.Image
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.image.ConvolveOp
import java.awt.image.Kernel
import java.io.File
import java.net.URI
import javax.imageio.ImageIO

private interface User32Wallpaper : StdCallLibrary {
    fun SystemParametersInfoW(uiAction: Int, uiParam: Int, pvParam: Any?, fWinIni: Int): Boolean

    companion object {
        val INSTANCE: User32Wallpaper = Native.load(
            "user32",
            User32Wallpaper::class.java,
            W32APIOptions.DEFAULT_OPTIONS
        )
        const val SPI_GETDESKWALLPAPER = 0x0073
        const val SPI_SETDESKWALLPAPER = 0x0014
        const val SPIF_UPDATEINIFILE = 0x01
        const val SPIF_SENDCHANGE = 0x02
    }
}

class WindowsWallpaperManager(
    private val themeRepository: ThemeRepository,
    private val paletteExtractor: ArtworkPaletteExtractor
) : WallpaperManager {

    override val isSupported: Boolean = true
    override val supportsLockScreen: Boolean = false

    override suspend fun applySongWallpaper(song: Song, style: WallpaperStyle): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            saveCurrentWallpaperIfNeeded()

            val palette = paletteExtractor.extractPalette(song.artworkUri)
            val accentColor = palette?.let { Color(it.accentArgb.toInt(), true) } ?: Color(0x7C, 0x5C, 0xFF)
            val bgColor = palette?.let { Color(it.darkBackgroundArgb.toInt(), true) } ?: Color(0x0D, 0x0D, 0x12)

            val width = 1920
            val height = 1080
            val canvas = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
            val g = canvas.createGraphics().apply {
                setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            }

            val artwork = loadArtwork(song.artworkUri)

            when (style) {
                WallpaperStyle.GRADIENT -> {
                    g.paint = GradientPaint(0f, 0f, bgColor, width.toFloat(), height.toFloat(), accentColor.darker().darker())
                    g.fillRect(0, 0, width, height)
                }
                WallpaperStyle.MINIMALIST -> {
                    g.color = bgColor
                    g.fillRect(0, 0, width, height)
                    g.color = accentColor
                    g.fillRoundRect(width / 2 - 220, height / 2 - 6, 440, 12, 12, 12)
                }
                WallpaperStyle.ARTISTIC -> {
                    g.paint = GradientPaint(0f, 0f, bgColor, width.toFloat(), height.toFloat(), accentColor.darker())
                    g.fillRect(0, 0, width, height)
                    g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.28f)
                    g.color = accentColor
                    g.fillOval(-200, -150, 900, 900)
                    g.fillOval(width - 650, height - 650, 850, 850)
                    g.composite = AlphaComposite.SrcOver
                    drawCenteredArtwork(g, artwork, width, height, 460)
                }
                WallpaperStyle.BLURRED_ARTWORK -> {
                    if (artwork != null) {
                        val blurred = blurImage(artwork, 480, 270)
                        g.drawImage(blurred, 0, 0, width, height, null)
                        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.45f)
                        g.color = Color.BLACK
                        g.fillRect(0, 0, width, height)
                        g.composite = AlphaComposite.SrcOver
                        drawCenteredArtwork(g, artwork, width, height, 520)
                    } else {
                        g.paint = GradientPaint(0f, 0f, bgColor, width.toFloat(), height.toFloat(), accentColor.darker())
                        g.fillRect(0, 0, width, height)
                    }
                }
                WallpaperStyle.ORIGINAL_ARTWORK -> {
                    g.color = bgColor
                    g.fillRect(0, 0, width, height)
                    drawCenteredArtwork(g, artwork, width, height, 680)
                }
                WallpaperStyle.ARTWORK_WITH_INFO -> {
                    g.paint = GradientPaint(0f, 0f, bgColor, width.toFloat(), height.toFloat(), accentColor.darker().darker())
                    g.fillRect(0, 0, width, height)
                    drawCenteredArtwork(g, artwork, width, height - 140, 480)
                    g.color = Color.WHITE
                    g.font = Font("SansSerif", Font.BOLD, 44)
                    val titleMetrics = g.fontMetrics
                    val titleX = (width - titleMetrics.stringWidth(song.title)) / 2
                    g.drawString(song.title, titleX.coerceAtLeast(60), height - 140)
                    g.color = Color(180, 180, 200)
                    g.font = Font("SansSerif", Font.PLAIN, 28)
                    val artistMetrics = g.fontMetrics
                    val artistX = (width - artistMetrics.stringWidth(song.artistName)) / 2
                    g.drawString(song.artistName, artistX.coerceAtLeast(60), height - 95)
                }
            }
            g.dispose()

            val outDir = File(System.getProperty("user.home"), ".vibra/wallpapers")
            if (!outDir.exists()) outDir.mkdirs()
            val outFile = File(outDir, "vibra_wallpaper.png")
            ImageIO.write(canvas, "png", outFile)

            val ok = User32Wallpaper.INSTANCE.SystemParametersInfoW(
                User32Wallpaper.SPI_SETDESKWALLPAPER,
                0,
                outFile.absolutePath,
                User32Wallpaper.SPIF_UPDATEINIFILE or User32Wallpaper.SPIF_SENDCHANGE
            )
            if (!ok) error("Windows SystemParametersInfoW failed to set wallpaper")
        }
    }

    private suspend fun saveCurrentWallpaperIfNeeded() {
        val existing = themeRepository.getSetting("previous_wallpaper_path")
        if (!existing.isNullOrBlank()) return
        val buffer = CharArray(512)
        val ok = User32Wallpaper.INSTANCE.SystemParametersInfoW(
            User32Wallpaper.SPI_GETDESKWALLPAPER,
            buffer.size,
            buffer,
            0
        )
        if (ok) {
            val currentPath = String(buffer).trimEnd('\u0000').trim()
            if (currentPath.isNotBlank() && !currentPath.contains("vibra_wallpaper.png")) {
                themeRepository.setSetting("previous_wallpaper_path", currentPath)
            }
        }
    }

    override suspend fun restorePreviousWallpaper(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val prev = themeRepository.getSetting("previous_wallpaper_path")
                ?.takeIf { it.isNotBlank() && File(it).exists() }
                ?: error("No previous wallpaper path saved")
            val ok = User32Wallpaper.INSTANCE.SystemParametersInfoW(
                User32Wallpaper.SPI_SETDESKWALLPAPER,
                0,
                prev,
                User32Wallpaper.SPIF_UPDATEINIFILE or User32Wallpaper.SPIF_SENDCHANGE
            )
            if (!ok) error("Failed to restore previous wallpaper")
        }
    }

    private fun loadArtwork(uri: String?): BufferedImage? {
        if (uri.isNullOrBlank()) return null
        return runCatching {
            when {
                uri.startsWith("http://") || uri.startsWith("https://") -> ImageIO.read(URI(uri).toURL())
                uri.startsWith("file:/") -> ImageIO.read(File(URI(uri)))
                else -> ImageIO.read(File(uri))
            }
        }.getOrNull()
    }

    private fun drawCenteredArtwork(g: Graphics2D, artwork: BufferedImage?, w: Int, h: Int, size: Int) {
        if (artwork == null) return
        val x = (w - size) / 2
        val y = (h - size) / 2
        g.drawImage(artwork.getScaledInstance(size, size, Image.SCALE_SMOOTH), x, y, size, size, null)
    }

    private fun blurImage(src: BufferedImage, targetW: Int, targetH: Int): BufferedImage {
        val scaled = BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB)
        val g = scaled.createGraphics()
        g.drawImage(src.getScaledInstance(targetW, targetH, Image.SCALE_FAST), 0, 0, null)
        g.dispose()
        val radius = 7
        val size = radius * 2 + 1
        val weight = 1f / (size * size)
        val kernel = Kernel(size, size, FloatArray(size * size) { weight })
        return ConvolveOp(kernel, ConvolveOp.EDGE_NO_OP, null).filter(scaled, null)
    }

    override suspend fun getFrequency(): WallpaperChangeFrequency {
        val raw = themeRepository.getSetting("wallpaper_frequency")
        return runCatching { WallpaperChangeFrequency.valueOf(raw ?: "") }
            .getOrDefault(WallpaperChangeFrequency.DISABLED)
    }

    override suspend fun setFrequency(frequency: WallpaperChangeFrequency) {
        themeRepository.setSetting("wallpaper_frequency", frequency.name)
    }
}
