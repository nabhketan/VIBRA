package com.vibra.shared.wireless

import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable
data class WirelessServerStatus(
    val relayUrl: String = "",
    val phoneId: String? = null,
    val phoneLabel: String = "",
    val paired: Boolean = false,
    val online: Boolean = false,
    val deviceModel: String = "",
    val androidApi: Int = 0,
    val storageMode: String = "INTERNAL_PRIMARY",
    val batteryPercent: Int = -1,
    val internalTotalBytes: Long = 0L,
    val internalFreeBytes: Long = 0L,
    val internalUsedBytes: Long = 0L,
    val vibraMusicBytes: Long = 0L,
    val vibraTempBytes: Long = 0L,
    val reserveBytes: Long = 0L,
    val lowStorage: Boolean = false,
    val songCount: Int = 0,
    val scopes: List<String> = emptyList(),
    val lastSyncAt: Long? = null,
    val lastError: String? = null
)

@Serializable
data class WirelessTransferItem(
    val id: String,
    val filename: String,
    val totalBytes: Long,
    val sentBytes: Long,
    val status: String, // QUEUED, UPLOADING, PAUSED, COMPLETED, CANCELLED, FAILED
    val error: String? = null
)

interface WirelessPhoneManager {
    val status: StateFlow<WirelessServerStatus>
    val transfers: StateFlow<List<WirelessTransferItem>>
    val errorLogs: StateFlow<List<String>>
    val isSupportedOnPlatform: Boolean

    suspend fun loadSavedConfig()
    suspend fun pair(relayUrl: String, pairCode: String): Result<WirelessServerStatus>
    suspend fun refreshStatus(): Result<WirelessServerStatus>
    suspend fun syncLibrary(): Result<Int>
    suspend fun uploadFile(localPath: String, relativeFolder: String = ""): Result<Song?>
    suspend fun uploadFolder(localFolderPath: String): Result<Int>
    fun pauseTransfer(id: String)
    fun resumeTransfer(id: String)
    fun cancelTransfer(id: String)
    suspend fun cleanupPhoneTemp(): Result<Int>
    suspend fun editRemoteMetadata(song: Song): Result<Unit>
    suspend fun deleteRemoteSong(songId: String): Result<Unit>
    suspend fun disconnect()
    suspend fun removePairedDevice()
}
