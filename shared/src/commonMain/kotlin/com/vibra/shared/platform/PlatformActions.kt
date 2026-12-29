package com.vibra.shared.platform

import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.StateFlow

expect class PlatformActions {
    val isOnline: StateFlow<Boolean>
    fun refreshNetworkStatus()
    fun shareSong(song: Song)
    fun openWithSong(song: Song)
    fun openUrlInBrowser(url: String): Result<Boolean>
    fun saveLrcFile(songId: String, content: String): Result<String>
    fun deleteSongFile(song: Song): Result<Boolean>
}
