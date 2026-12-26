package com.vibra.shared.theme

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Image
import java.awt.image.BufferedImage
import java.io.File
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO

actual class ArtworkPaletteExtractor {

    private val cache = ConcurrentHashMap<String, DynamicPalette>()

    actual suspend fun extractPalette(artworkUri: String?): DynamicPalette? = withContext(Dispatchers.IO) {
        if (artworkUri.isNullOrBlank()) return@withContext null
        cache[artworkUri]?.let { return@withContext it }

        val sourceImage = runCatching {
            when {
                artworkUri.startsWith("http://") || artworkUri.startsWith("https://") -> {
                    ImageIO.read(URI(artworkUri).toURL())
                }
                artworkUri.startsWith("file:/") -> {
                    ImageIO.read(File(URI(artworkUri)))
                }
                else -> {
                    ImageIO.read(File(artworkUri))
                }
            }
        }.getOrNull() ?: return@withContext null

        val size = 32
        val scaled = sourceImage.getScaledInstance(size, size, Image.SCALE_FAST)
        val buffered = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = buffered.createGraphics()
        g.drawImage(scaled, 0, 0, null)
        g.dispose()

        val pixels = buffered.getRGB(0, 0, size, size, null, 0, size)
        val palette = PaletteColorMath.computePaletteFromPixels(pixels)
        if (palette != null) {
            cache[artworkUri] = palette
        }
        palette
    }
}
