package com.vibra.shared.domain.interfaces

import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.Flow

data class ScanProgress(
    val isScanning: Boolean = false,
    val scannedCount: Int = 0,
    val currentFile: String? = null,
    val error: String? = null
)

interface DeviceMediaScanner {
    val scanProgress: Flow<ScanProgress>
    suspend fun scanDefaultLocations(): List<Song>
    suspend fun scanFolder(folderPath: String): List<Song>
    suspend fun cancelScan()
    suspend fun addWatchedFolder(folderPath: String)
    suspend fun getWatchedFolders(): List<String>
    suspend fun removeWatchedFolder(folderPath: String)
}
