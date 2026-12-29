package com.vibra

import android.Manifest
import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.util.Rational
import androidx.core.content.ContextCompat
import com.vibra.service.FloatingMiniPlayerService
import com.vibra.shared.domain.interfaces.AudioPlayer
import com.vibra.ui.VoiceSearchEvent
import org.koin.android.ext.android.inject
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.vibra.service.VibraPlaybackService

class MainActivity : ComponentActivity() {

    private val audioPlayer: AudioPlayer by inject()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var pendingFolderCallback: ((String) -> Unit)? = null
    private var pendingImageCallback: ((String) -> Unit)? = null
    private var pendingVoiceCallback: ((VoiceSearchEvent) -> Unit)? = null

    private fun hasNetworkConnection(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun launchVoiceRecognizer(callback: (VoiceSearchEvent) -> Unit) {
        if (!hasNetworkConnection()) {
            callback(VoiceSearchEvent.Error("No internet connection. Connect to the internet for voice search."))
            pendingVoiceCallback = null
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak a song, artist, or album")
        }
        runCatching {
            callback(VoiceSearchEvent.Listening)
            voiceSearchLauncher.launch(intent)
        }.onFailure {
            pendingVoiceCallback = null
            callback(VoiceSearchEvent.Error("Voice recognition is unavailable on this device."))
        }
    }

    private val voicePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val cb = pendingVoiceCallback
        if (granted && cb != null) {
            launchVoiceRecognizer(cb)
        } else {
            cb?.invoke(VoiceSearchEvent.Error("Microphone permission denied. Please allow microphone access to use voice search."))
            pendingVoiceCallback = null
        }
    }

    private val voiceSearchLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = pendingVoiceCallback
        pendingVoiceCallback = null
        if (result.resultCode == RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val text = matches?.firstOrNull()
            if (!text.isNullOrBlank()) {
                cb?.invoke(VoiceSearchEvent.Success(text))
            } else {
                cb?.invoke(VoiceSearchEvent.Error("No speech recognized. Please try speaking again."))
            }
        } else {
            cb?.invoke(VoiceSearchEvent.Error("No speech recognized. Please try speaking again."))
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            pendingFolderCallback?.invoke(uri.toString())
        }
        pendingFolderCallback = null
    }

    private val imagePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val savedPath = runCatching {
                val mime = contentResolver.getType(uri).orEmpty()
                val ext = when {
                    mime.contains("png") -> "png"
                    mime.contains("webp") -> "webp"
                    mime.contains("bmp") -> "bmp"
                    else -> "jpg"
                }
                val dir = java.io.File(filesDir, "artwork")
                if (!dir.exists()) dir.mkdirs()
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest("${uri}_${System.currentTimeMillis()}".toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                    .take(24)
                val dest = java.io.File(dir, "cover_$digest.$ext")
                contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                if (dest.exists() && dest.length() > 0L) dest.toURI().toString() else uri.toString()
            }.getOrDefault(uri.toString())
            pendingImageCallback?.invoke(savedPath)
        }
        pendingImageCallback = null
    }

    override fun onStart() {
        super.onStart()
        stopService(Intent(this, FloatingMiniPlayerService::class.java))
        val sessionToken = SessionToken(this, ComponentName(this, VibraPlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, sessionToken).buildAsync()
        controllerFuture?.addListener({}, MoreExecutors.directExecutor())
    }

    override fun onStop() {
        if (audioPlayer.playbackState.value.isPlaying && Settings.canDrawOverlays(this) && !isInPictureInPictureMode) {
            runCatching { startService(Intent(this, FloatingMiniPlayerService::class.java)) }
        }
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            com.vibra.ui.VibraApp(
                onRequestPermissions = {
                    val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Manifest.permission.READ_MEDIA_AUDIO
                    } else {
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    }
                    permissionLauncher.launch(arrayOf(audioPerm))
                },
                onRequestAudioPermission = {
                    permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
                },
                onVoiceSearch = { callback ->
                    pendingVoiceCallback = callback
                    val granted = ContextCompat.checkSelfPermission(
                        this,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        launchVoiceRecognizer(callback)
                    } else {
                        voicePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onEnterPip = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val params = PictureInPictureParams.Builder()
                            .setAspectRatio(Rational(16, 9))
                            .build()
                        enterPictureInPictureMode(params)
                    }
                },
                onRequestOverlayPermission = {
                    if (!Settings.canDrawOverlays(this)) {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                        runCatching { startActivity(intent) }
                    }
                },
                onPickFolder = { callback ->
                    pendingFolderCallback = callback
                    folderPickerLauncher.launch(null)
                },
                onPickImage = { callback ->
                    pendingImageCallback = callback
                    imagePickerLauncher.launch(arrayOf("image/*"))
                }
            )
        }
    }
}
