package com.vibra.shared.wireless

import com.vibra.shared.domain.model.Song
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android client-side stub; the dedicated phone server runs in the standalone
 * Java :phoneServerApp companion app for API 24+ compatibility.
 */
class AndroidWirelessPhoneManager : WirelessPhoneManager {
    private val _status = MutableStateFlow(WirelessServerStatus())
    override val status: StateFlow<WirelessServerStatus> = _status.asStateFlow()
    private val _transfers = MutableStateFlow<List<WirelessTransferItem>>(emptyList())
    override val transfers: StateFlow<List<WirelessTransferItem>> = _transfers.asStateFlow()
    private val _errorLogs = MutableStateFlow<List<String>>(emptyList())
    override val errorLogs: StateFlow<List<String>> = _errorLogs.asStateFlow()
    override val isSupportedOnPlatform: Boolean = false

    override suspend fun loadSavedConfig() {}
    override suspend fun pair(relayUrl: String, pairCode: String): Result<WirelessServerStatus> =
        Result.failure(UnsupportedOperationException("Use the VIBRA Music Server app on Android."))
    override suspend fun refreshStatus(): Result<WirelessServerStatus> =
        Result.failure(UnsupportedOperationException("Desktop-only remote client."))
    override suspend fun syncLibrary(): Result<Int> =
        Result.failure(UnsupportedOperationException("Desktop-only remote client."))
    override suspend fun uploadFile(localPath: String, relativeFolder: String): Result<Song?> =
        Result.failure(UnsupportedOperationException("Desktop-only remote client."))
    override suspend fun uploadFolder(localFolderPath: String): Result<Int> =
        Result.failure(UnsupportedOperationException("Desktop-only remote client."))
    override fun pauseTransfer(id: String) {}
    override fun resumeTransfer(id: String) {}
    override fun cancelTransfer(id: String) {}
    override suspend fun cleanupPhoneTemp(): Result<Int> =
        Result.failure(UnsupportedOperationException("Desktop-only remote client."))
    override suspend fun editRemoteMetadata(song: Song): Result<Unit> =
        Result.failure(UnsupportedOperationException("Desktop-only remote client."))
    override suspend fun deleteRemoteSong(songId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Desktop-only remote client."))
    override suspend fun disconnect() {}
    override suspend fun removePairedDevice() {}
}
