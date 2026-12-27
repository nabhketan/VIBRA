package com.vibra.shared.platform

import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.NetworkInterface
import java.net.URI

actual class PlatformActions {

    private val _isOnline = MutableStateFlow(checkCurrentNetwork())
    actual val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private fun checkCurrentNetwork(): Boolean {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            interfaces.toList().any { it.isUp && !it.isLoopback }
        }.getOrDefault(true)
    }

    actual fun refreshNetworkStatus() {
        _isOnline.value = checkCurrentNetwork()
    }

    actual fun shareSong(song: Song) {
        val isOnlineTrack = song.sourceType != SourceType.LOCAL || !song.streamUrl.isNullOrBlank()
        if (!isOnlineTrack) {
            val file = File(song.filePath)
            if (file.exists()) {
                runCatching {
                    ProcessBuilder("explorer.exe", "/select,${file.absolutePath}").start()
                }
                return
            }
        }
        val text = "${song.title} — ${song.artistName}\n${song.streamUrl ?: song.filePath}"
        runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        }
    }

    actual fun openWithSong(song: Song) {
        if (song.sourceType != SourceType.LOCAL && !song.streamUrl.isNullOrBlank()) {
            runCatching {
                if (Desktop.isDesktopSupported()) {
                    Desktop.getDesktop().browse(URI(song.streamUrl))
                }
            }
            return
        }
        val file = File(song.filePath)
        if (file.exists()) {
            runCatching {
                ProcessBuilder("rundll32.exe", "shell32.dll,OpenAs_RunDLL", file.absolutePath).start()
            }
        }
    }

    actual fun deleteSongFile(song: Song): Result<Boolean> {
        if (song.sourceType != SourceType.LOCAL) {
            return Result.failure(UnsupportedOperationException("Online streams have no local file to delete"))
        }
        val file = File(song.filePath)
        return runCatching {
            if (!file.exists() || !file.isFile) {
                error("File not found or unavailable: ${file.name}")
            }
            if (!file.delete()) {
                error("Could not delete file (protected or currently playing): ${file.name}")
            }
            true
        }
    }
}
