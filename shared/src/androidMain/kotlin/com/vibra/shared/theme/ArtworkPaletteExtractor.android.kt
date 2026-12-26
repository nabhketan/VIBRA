package com.vibra.shared.theme

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

actual class ArtworkPaletteExtractor(private val context: Context) {

    private val cache = ConcurrentHashMap<String, DynamicPalette>()

    actual suspend fun extractPalette(artworkUri: String?): DynamicPalette? = withContext(Dispatchers.IO) {
        if (artworkUri.isNullOrBlank()) return@withContext null
        cache[artworkUri]?.let { return@withContext it }

        val bitmap = runCatching {
            val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
            if (artworkUri.startsWith("http://") || artworkUri.startsWith("https://")) {
                URL(artworkUri).openStream().use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            } else {
                context.contentResolver.openInputStream(Uri.parse(artworkUri))?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }
        }.getOrNull() ?: return@withContext null

        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()

        val palette = PaletteColorMath.computePaletteFromPixels(pixels)
        if (palette != null) {
            cache[artworkUri] = palette
        }
        palette
    }
}
