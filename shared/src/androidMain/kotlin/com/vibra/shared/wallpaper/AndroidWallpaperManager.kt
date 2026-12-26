package com.vibra.shared.wallpaper

import android.app.WallpaperManager as AndroidSysWallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.net.Uri
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.domain.interfaces.WallpaperManager
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.WallpaperChangeFrequency
import com.vibra.shared.domain.model.WallpaperStyle
import com.vibra.shared.theme.ArtworkPaletteExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

class AndroidWallpaperManager(
    private val context: Context,
    private val themeRepository: ThemeRepository,
    private val paletteExtractor: ArtworkPaletteExtractor
) : WallpaperManager {

    override val isSupported: Boolean = true
    override val supportsLockScreen: Boolean = true

    override suspend fun applySongWallpaper(song: Song, style: WallpaperStyle): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val palette = paletteExtractor.extractPalette(song.artworkUri)
            val accent = palette?.accentArgb?.toInt() ?: Color.parseColor("#FF7C5CFF")
            val bg = palette?.darkBackgroundArgb?.toInt() ?: Color.parseColor("#FF0D0D12")

            val width = 1080
            val height = 1920
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)

            val artwork = loadArtworkBitmap(song.artworkUri)

            when (style) {
                WallpaperStyle.GRADIENT, WallpaperStyle.BLURRED_ARTWORK, WallpaperStyle.ARTISTIC -> {
                    paint.shader = LinearGradient(
                        0f, 0f, width.toFloat(), height.toFloat(),
                        bg, accent, Shader.TileMode.CLAMP
                    )
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                    paint.shader = null
                    if (artwork != null) {
                        val size = 720
                        val left = (width - size) / 2
                        val top = (height - size) / 2
                        canvas.drawBitmap(artwork, null, Rect(left, top, left + size, top + size), paint)
                    }
                }
                WallpaperStyle.MINIMALIST -> {
                    canvas.drawColor(bg)
                    paint.color = accent
                    canvas.drawRoundRect(width / 2f - 180f, height / 2f - 8f, width / 2f + 180f, height / 2f + 8f, 8f, 8f, paint)
                }
                WallpaperStyle.ORIGINAL_ARTWORK -> {
                    canvas.drawColor(bg)
                    if (artwork != null) {
                        val size = 900
                        val left = (width - size) / 2
                        val top = (height - size) / 2
                        canvas.drawBitmap(artwork, null, Rect(left, top, left + size, top + size), paint)
                    }
                }
                WallpaperStyle.ARTWORK_WITH_INFO -> {
                    paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), bg, accent, Shader.TileMode.CLAMP)
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
                    paint.shader = null
                    if (artwork != null) {
                        val size = 700
                        val left = (width - size) / 2
                        val top = (height - size) / 2 - 120
                        canvas.drawBitmap(artwork, null, Rect(left, top, left + size, top + size), paint)
                    }
                    paint.color = Color.WHITE
                    paint.textSize = 56f
                    paint.textAlign = Paint.Align.CENTER
                    canvas.drawText(song.title, width / 2f, height - 340f, paint)
                    paint.color = Color.LTGRAY
                    paint.textSize = 40f
                    canvas.drawText(song.artistName, width / 2f, height - 275f, paint)
                }
            }

            artwork?.recycle()
            val sysWallpaper = AndroidSysWallpaperManager.getInstance(context)
            sysWallpaper.setBitmap(bitmap)
            bitmap.recycle()
        }
    }

    private fun loadArtworkBitmap(uri: String?): Bitmap? {
        if (uri.isNullOrBlank()) return null
        return runCatching {
            if (uri.startsWith("http://") || uri.startsWith("https://")) {
                URL(uri).openStream().use { BitmapFactory.decodeStream(it) }
            } else {
                context.contentResolver.openInputStream(Uri.parse(uri))?.use {
                    BitmapFactory.decodeStream(it)
                }
            }
        }.getOrNull()
    }

    override suspend fun restorePreviousWallpaper(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            AndroidSysWallpaperManager.getInstance(context).clear()
        }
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
