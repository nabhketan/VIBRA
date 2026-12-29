package com.vibra.shared.platform

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.core.content.FileProvider
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest

actual class PlatformActions(private val context: Context) {

    private val _isOnline = MutableStateFlow(checkCurrentNetwork())
    actual val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    init {
        runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _isOnline.value = true
                }

                override fun onLost(network: Network) {
                    _isOnline.value = checkCurrentNetwork()
                }
            })
        }
    }

    private fun checkCurrentNetwork(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    actual fun refreshNetworkStatus() {
        _isOnline.value = checkCurrentNetwork()
    }

    private fun resolveShareableUri(song: Song): Uri? {
        val path = song.filePath
        return when {
            path.startsWith("content://") -> Uri.parse(path)
            else -> {
                val file = if (path.startsWith("file://")) File(Uri.parse(path).path ?: path) else File(path)
                if (file.exists()) {
                    runCatching {
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    }.getOrElse { Uri.fromFile(file) }
                } else null
            }
        }
    }

    actual fun shareSong(song: Song) {
        val isOnlineTrack = song.sourceType != SourceType.LOCAL || !song.streamUrl.isNullOrBlank()
        val intent = if (isOnlineTrack) {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "${song.title} — ${song.artistName}")
                putExtra(Intent.EXTRA_TEXT, "${song.title} by ${song.artistName}\n${song.streamUrl ?: song.filePath}")
            }
        } else {
            val uri = resolveShareableUri(song)
            if (uri != null) {
                Intent(Intent.ACTION_SEND).apply {
                    type = song.mimeType ?: "audio/*"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "${song.title} — ${song.artistName}")
                }
            }
        }
        val chooser = Intent.createChooser(intent, "Share ${song.title}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    actual fun openWithSong(song: Song) {
        val uri = if (song.sourceType != SourceType.LOCAL && !song.streamUrl.isNullOrBlank()) {
            Uri.parse(song.streamUrl)
        } else {
            resolveShareableUri(song) ?: Uri.parse(song.filePath)
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, song.mimeType ?: "audio/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Open ${song.title} with").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    actual fun openUrlInBrowser(url: String): Result<Boolean> {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://") && !trimmed.startsWith("http://")) {
            return Result.failure(IllegalArgumentException("Only HTTP/HTTPS URLs can be opened in the browser"))
        }
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }
    }

    actual fun saveLrcFile(songId: String, content: String): Result<String> {
        return runCatching {
            val dir = File(context.filesDir, "lyrics")
            if (!dir.exists() && !dir.mkdirs()) {
                error("Could not create local lyrics directory: ${dir.absolutePath}")
            }
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(songId.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
                .take(24)
            val file = File(dir, "track_$digest.lrc")
            file.writeText(content, Charsets.UTF_8)
            file.absolutePath
        }
    }

    actual fun deleteSongFile(song: Song): Result<Boolean> {
        if (song.sourceType != SourceType.LOCAL) {
            return Result.failure(UnsupportedOperationException("Online streams have no local file to delete"))
        }
        val path = song.filePath
        return runCatching {
            when {
                path.startsWith("content://") -> {
                    val rows = context.contentResolver.delete(Uri.parse(path), null, null)
                    if (rows > 0) true
                    else error("File could not be deleted (protected, unavailable, or permission required)")
                }
                else -> {
                    val file = if (path.startsWith("file://")) File(Uri.parse(path).path ?: path) else File(path)
                    if (!file.exists()) error("File not found on disk: ${file.name}")
                    if (!file.delete()) error("Permission denied or file is in use: ${file.name}")
                    true
                }
            }
        }
    }
}
