package com.vibra.shared.domain.interfaces

import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.WallpaperChangeFrequency
import com.vibra.shared.domain.model.WallpaperStyle

interface WallpaperManager {
    val isSupported: Boolean
    val supportsLockScreen: Boolean

    suspend fun applySongWallpaper(song: Song, style: WallpaperStyle): Result<Unit>
    suspend fun restorePreviousWallpaper(): Result<Unit>
    suspend fun getFrequency(): WallpaperChangeFrequency
    suspend fun setFrequency(frequency: WallpaperChangeFrequency)
}
