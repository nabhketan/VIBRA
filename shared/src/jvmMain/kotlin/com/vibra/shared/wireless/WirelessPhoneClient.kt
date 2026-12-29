package com.vibra.shared.wireless

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.vibra.shared.domain.interfaces.MusicRepository
import com.vibra.shared.domain.interfaces.ThemeRepository
import com.vibra.shared.domain.model.Song
import com.vibra.shared.domain.model.SourceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Windows Desktop Wireless Phone Music Server client.
 * Uses a loopback-only authenticated HTTP proxy (127.0.0.1:<port>/<random-nonce>/stream/:songId)
 * so VlcjAudioPlayer gets native HTTP Range (206 Partial Content) seeking while NEVER putting
 * relay authentication credentials in URL query parameters.
 */
class DesktopWirelessPhoneManager(
    private val musicRepository: MusicRepository,
    private val themeRepository: ThemeRepository
) : WirelessPhoneManager {

    override val isSupportedOnPlatform: Boolean = true

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow(WirelessServerStatus())
    override val status: StateFlow<WirelessServerStatus> = _status.asStateFlow()
    private val _transfers = MutableStateFlow<List<WirelessTransferItem>>(emptyList())
    override val transfers: StateFlow<List<WirelessTransferItem>> = _transfers.asStateFlow()
    private val _errorLogs = MutableStateFlow<List<String>>(emptyList())
    override val errorLogs: StateFlow<List<String>> = _errorLogs.asStateFlow()

    private val transferControl = ConcurrentHashMap<String, String>() // id -> RUN | PAUSE | CANCEL
    private var desktopToken: String? = null
    private var proxyServer: HttpServer? = null
    private var proxyPort: Int = 0
    private val proxyNonce: String = run {
        val raw = ByteArray(18)
        SecureRandom().nextBytes(raw)
        Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    private fun ensureLoopbackProxy() {
        if (proxyServer != null) return
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        proxyPort = server.address.port
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/$proxyNonce/stream/") { exchange -> handleLoopbackStream(exchange) }
        server.start()
        proxyServer = server
    }

    private fun localStreamUrlFor(songId: String): String {
        ensureLoopbackProxy()
        return "http://127.0.0.1:$proxyPort/$proxyNonce/stream/$songId"
    }

    private fun handleLoopbackStream(exchange: HttpExchange) {
        val token = desktopToken
        val baseUrl = _status.value.relayUrl.trimEnd('/')
        if (token.isNullOrBlank() || baseUrl.isBlank()) {
            exchange.sendResponseHeaders(503, -1)
            exchange.close()
            return
        }
        val songId = exchange.requestURI.path.substringAfter("/$proxyNonce/stream/").substringBefore('/')
        var upstream: HttpURLConnection? = null
        try {
            upstream = (URL("$baseUrl/api/stream/$songId").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Authorization", "Bearer $token")
                exchange.requestHeaders.getFirst("Range")?.let { setRequestProperty("Range", it) }
            }
            val code = upstream.responseCode
            upstream.getHeaderField("Content-Type")?.let { exchange.responseHeaders.add("Content-Type", it) }
            upstream.getHeaderField("Accept-Ranges")?.let { exchange.responseHeaders.add("Accept-Ranges", it) }
            upstream.getHeaderField("Content-Range")?.let { exchange.responseHeaders.add("Content-Range", it) }
            val len = upstream.contentLengthLong
            exchange.sendResponseHeaders(code, if (len >= 0L) len else 0L)
            val stream = if (code in 200..299) upstream.inputStream else upstream.errorStream
            if (stream != null) {
                stream.use { input ->
                    exchange.responseBody.use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            out.write(buf, 0, r)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            logError("Stream proxy error ($songId): ${e.message}")
            runCatching { exchange.sendResponseHeaders(502, -1) }
        } finally {
            upstream?.disconnect()
            exchange.close()
        }
    }

    override suspend fun loadSavedConfig() {
        val relay = themeRepository.getSetting("wireless_relay_url").orEmpty()
        val token = themeRepository.getSetting("wireless_desktop_token")
        val phoneId = themeRepository.getSetting("wireless_phone_id")
        val phoneLabel = themeRepository.getSetting("wireless_phone_label").orEmpty()
        desktopToken = token
        if (relay.isNotBlank() && !token.isNullOrBlank()) {
            ensureLoopbackProxy()
            _status.value = WirelessServerStatus(
                relayUrl = relay,
                phoneId = phoneId,
                phoneLabel = phoneLabel,
                paired = true
            )
            runCatching { refreshStatus() }
        }
    }

    override suspend fun pair(relayUrl: String, pairCode: String): Result<WirelessServerStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val base = relayUrl.trim().trimEnd('/')
            require(base.startsWith("https://") || base.startsWith("http://")) {
                "Relay URL must start with https:// (or local http://)"
            }
            val code = pairCode.trim().uppercase()
            require(code.length >= 6) { "Enter the pairing code displayed on your phone." }

            val body = buildJsonObject {
                put("pairCode", code)
                put("desktopLabel", "VIBRA Desktop")
            }.toString()
            val resp = httpJson("POST", "$base/api/pair/exchange", null, body)
            val token = resp["desktopToken"]?.jsonPrimitive?.content ?: error("Relay did not return desktopToken")
            val phoneId = resp["phoneId"]?.jsonPrimitive?.content
            val label = resp["phoneLabel"]?.jsonPrimitive?.content ?: "VIBRA Phone"
            val scopes = resp["scopes"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()

            desktopToken = token
            themeRepository.setSetting("wireless_relay_url", base)
            themeRepository.setSetting("wireless_desktop_token", token)
            phoneId?.let { themeRepository.setSetting("wireless_phone_id", it) }
            themeRepository.setSetting("wireless_phone_label", label)
            ensureLoopbackProxy()

            val updated = WirelessServerStatus(
                relayUrl = base,
                phoneId = phoneId,
                phoneLabel = label,
                paired = true,
                scopes = scopes
            )
            _status.value = updated
            refreshStatus().getOrDefault(updated)
        }.onFailure { logError("Pairing failed: ${it.message}") }
    }

    override suspend fun refreshStatus(): Result<WirelessServerStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val base = _status.value.relayUrl.trimEnd('/')
            val token = desktopToken ?: error("Not paired")
            val resp = httpJson("GET", "$base/api/phone/status", token, null)
            val updated = _status.value.copy(
                online = resp["online"]?.jsonPrimitive?.booleanOrNull ?: false,
                deviceModel = resp["deviceModel"]?.jsonPrimitive?.content ?: _status.value.deviceModel,
                androidApi = resp["androidApi"]?.jsonPrimitive?.intOrNull ?: 0,
                batteryPercent = resp["batteryPercent"]?.jsonPrimitive?.intOrNull ?: -1,
                internalTotalBytes = resp["internalTotalBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                internalFreeBytes = resp["internalFreeBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                internalUsedBytes = resp["internalUsedBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                vibraMusicBytes = resp["vibraMusicBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                vibraTempBytes = resp["vibraTempBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                reserveBytes = resp["reserveBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                lowStorage = resp["lowStorage"]?.jsonPrimitive?.booleanOrNull ?: false,
                songCount = resp["songCount"]?.jsonPrimitive?.intOrNull ?: 0,
                scopes = resp["scopes"]?.jsonArray?.map { it.jsonPrimitive.content } ?: _status.value.scopes,
                lastError = null
            )
            _status.value = updated
            updated
        }.onFailure {
            _status.update { cur -> cur.copy(online = false, lastError = it.message) }
            logError("Status refresh failed: ${it.message}")
        }
    }

    override suspend fun syncLibrary(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val base = _status.value.relayUrl.trimEnd('/')
            val token = desktopToken ?: error("Not paired")
            ensureLoopbackProxy()
            val imported = mutableListOf<Song>()
            var offset = 0
            val pageSize = 100
            while (true) {
                val resp = httpJson("GET", "$base/api/phone/library?offset=$offset&limit=$pageSize", token, null)
                val arr: JsonArray = resp["songs"]?.jsonArray ?: break
                if (arr.isEmpty()) break
                for (el in arr) {
                    val obj = el.jsonObject
                    val remoteId = obj["id"]?.jsonPrimitive?.content ?: continue
                    val title = obj["title"]?.jsonPrimitive?.content ?: "Untitled"
                    val artist = obj["artist"]?.jsonPrimitive?.content ?: "Unknown Artist"
                    val album = obj["album"]?.jsonPrimitive?.content ?: "Unknown Album"
                    val durationMs = obj["durationMs"]?.jsonPrimitive?.longOrNull ?: 0L
                    val filename = obj["filename"]?.jsonPrimitive?.content ?: "$remoteId.mp3"
                    imported.add(
                        Song(
                            id = "remote_$remoteId",
                            title = title,
                            artistName = artist,
                            albumTitle = album,
                            albumArtist = obj["albumArtist"]?.jsonPrimitive?.content,
                            genre = obj["genre"]?.jsonPrimitive?.content,
                            year = obj["year"]?.jsonPrimitive?.intOrNull,
                            trackNumber = obj["trackNumber"]?.jsonPrimitive?.intOrNull,
                            discNumber = obj["discNumber"]?.jsonPrimitive?.intOrNull,
                            composer = obj["composer"]?.jsonPrimitive?.content,
                            durationMs = durationMs,
                            filePath = "vibra-phone://$remoteId/$filename",
                            normalizedPath = "vibra-phone://$remoteId",
                            sourceType = SourceType.WIRELESS_PHONE,
                            streamUrl = localStreamUrlFor(remoteId),
                            mimeType = obj["mimeType"]?.jsonPrimitive?.content,
                            dateAdded = obj["modifiedAt"]?.jsonPrimitive?.longOrNull ?: System.currentTimeMillis(),
                            fileSizeBytes = obj["fileSize"]?.jsonPrimitive?.longOrNull,
                            audioFormat = obj["format"]?.jsonPrimitive?.content,
                            fileFingerprint = obj["sha256"]?.jsonPrimitive?.content,
                            isAvailable = true
                        )
                    )
                }
                if (arr.size < pageSize) break
                offset += arr.size
            }
            if (imported.isNotEmpty()) {
                musicRepository.upsertSongs(imported)
            }
            _status.update { it.copy(lastSyncAt = System.currentTimeMillis(), songCount = imported.size, online = true) }
            imported.size
        }.onFailure { logError("Library sync failed: ${it.message}") }
    }

    override suspend fun uploadFile(localPath: String, relativeFolder: String): Result<Song?> = withContext(Dispatchers.IO) {
        val file = File(localPath)
        val transferId = UUID.randomUUID().toString()
        runCatching {
            require(file.isFile) { "File not found: $localPath" }
            val base = _status.value.relayUrl.trimEnd('/')
            val token = desktopToken ?: error("Not paired")
            val sha = sha256File(file)
            val totalSize = file.length()
            transferControl[transferId] = "RUN"
            updateTransfer(WirelessTransferItem(transferId, file.name, totalSize, 0L, "UPLOADING"))

            val initBody = buildJsonObject {
                put("filename", file.name)
                put("folder", relativeFolder)
                put("size", totalSize)
                put("sha256", sha)
            }.toString()
            val initResp = httpJson("POST", "$base/api/uploads/init", token, initBody)
            if (initResp["duplicate"]?.jsonPrimitive?.booleanOrNull == true) {
                updateTransfer(WirelessTransferItem(transferId, file.name, totalSize, totalSize, "COMPLETED"))
                return@runCatching null
            }

            val jobId = initResp["jobId"]?.jsonPrimitive?.content ?: error("Missing upload jobId")
            var offset = initResp["receivedBytes"]?.jsonPrimitive?.longOrNull ?: 0L
            var chunkIdx = initResp["nextChunkIndex"]?.jsonPrimitive?.intOrNull ?: 0
            val chunkSize = 256 * 1024

            RandomAccessFile(file, "r").use { raf ->
                val buf = ByteArray(chunkSize)
                while (offset < totalSize) {
                    val ctl = transferControl[transferId] ?: "RUN"
                    if (ctl == "CANCEL") {
                        runCatching { httpJson("POST", "$base/api/uploads/$jobId/cancel", token, "{}") }
                        updateTransfer(WirelessTransferItem(transferId, file.name, totalSize, offset, "CANCELLED"))
                        return@runCatching null
                    }
                    if (ctl == "PAUSE") {
                        updateTransfer(WirelessTransferItem(transferId, file.name, totalSize, offset, "PAUSED"))
                        Thread.sleep(300L)
                        continue
                    }
                    raf.seek(offset)
                    val read = raf.read(buf)
                    if (read <= 0) break
                    val payload = if (read == buf.size) buf else buf.copyOf(read)
                    httpBinaryPut("$base/api/uploads/$jobId/chunk/$chunkIdx", token, offset, payload)
                    offset += read
                    chunkIdx++
                    updateTransfer(WirelessTransferItem(transferId, file.name, totalSize, offset, "UPLOADING"))
                }
            }

            val completeBody = buildJsonObject { put("sha256", sha) }.toString()
            httpJson("POST", "$base/api/uploads/$jobId/complete", token, completeBody)
            updateTransfer(WirelessTransferItem(transferId, file.name, totalSize, totalSize, "COMPLETED"))
            syncLibrary()
            null
        }.onFailure {
            updateTransfer(WirelessTransferItem(transferId, file.name, file.length(), 0L, "FAILED", it.message))
            logError("Upload failed (${file.name}): ${it.message}")
        }
    }

    override suspend fun uploadFolder(localFolderPath: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val root = File(localFolderPath)
            require(root.isDirectory) { "Folder not found: $localFolderPath" }
            val exts = setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus")
            var uploaded = 0
            root.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in exts }
                .forEach { f ->
                    val relParent = f.parentFile?.toRelativeString(root)?.replace('\\', '/')?.takeIf { it != "." }.orEmpty()
                    if (uploadFile(f.absolutePath, relParent).isSuccess) uploaded++
                }
            uploaded
        }
    }

    override fun pauseTransfer(id: String) {
        transferControl[id] = "PAUSE"
    }

    override fun resumeTransfer(id: String) {
        transferControl[id] = "RUN"
    }

    override fun cancelTransfer(id: String) {
        transferControl[id] = "CANCEL"
    }

    override suspend fun cleanupPhoneTemp(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val base = _status.value.relayUrl.trimEnd('/')
            val token = desktopToken ?: error("Not paired")
            val resp = httpJson("POST", "$base/api/phone/storage/cleanup", token, "{}")
            resp["removedFiles"]?.jsonPrimitive?.intOrNull ?: 0
        }.onFailure { logError("Temp cleanup failed: ${it.message}") }
    }

    override suspend fun editRemoteMetadata(song: Song): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = _status.value.relayUrl.trimEnd('/')
            val token = desktopToken ?: error("Not paired")
            val remoteId = song.id.removePrefix("remote_")
            val body = buildJsonObject {
                put("title", song.title)
                put("artist", song.artistName)
                put("album", song.albumTitle)
                song.albumArtist?.let { put("albumArtist", it) }
                song.genre?.let { put("genre", it) }
                song.year?.let { put("year", it) }
                song.trackNumber?.let { put("trackNumber", it) }
                song.discNumber?.let { put("discNumber", it) }
                song.composer?.let { put("composer", it) }
            }.toString()
            httpJson("PUT", "$base/api/phone/songs/$remoteId/metadata", token, body)
            Unit
        }.onFailure { logError("Remote metadata edit failed: ${it.message}") }
    }

    override suspend fun deleteRemoteSong(songId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val base = _status.value.relayUrl.trimEnd('/')
            val token = desktopToken ?: error("Not paired")
            val remoteId = songId.removePrefix("remote_")
            httpJson("DELETE", "$base/api/phone/songs/$remoteId", token, null)
            musicRepository.deleteSong(songId)
            Unit
        }.onFailure { logError("Remote delete failed: ${it.message}") }
    }

    override suspend fun disconnect() {
        _status.update { it.copy(online = false) }
    }

    override suspend fun removePairedDevice() {
        val base = _status.value.relayUrl.trimEnd('/')
        val token = desktopToken
        if (base.isNotBlank() && !token.isNullOrBlank()) {
            runCatching { httpJson("POST", "$base/api/pair/revoke", token, "{}") }
        }
        desktopToken = null
        themeRepository.setSetting("wireless_desktop_token", "")
        themeRepository.setSetting("wireless_phone_id", "")
        themeRepository.setSetting("wireless_phone_label", "")
        _status.value = WirelessServerStatus()
    }

    private fun updateTransfer(item: WirelessTransferItem) {
        _transfers.update { list ->
            val idx = list.indexOfFirst { it.id == item.id }
            if (idx >= 0) list.toMutableList().apply { this[idx] = item }
            else listOf(item) + list.take(29)
        }
    }

    private fun logError(msg: String) {
        _errorLogs.update { (listOf(msg) + it).take(30) }
    }

    private fun httpJson(method: String, url: String, bearer: String?, body: String?): JsonObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 30_000
            if (!bearer.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $bearer")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                error("HTTP $code: $text")
            }
            if (text.isBlank()) JsonObject(emptyMap()) else json.parseToJsonElement(text).jsonObject
        } finally {
            conn.disconnect()
        }
    }

    private fun httpBinaryPut(url: String, bearer: String, offset: Long, data: ByteArray) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Authorization", "Bearer $bearer")
            setRequestProperty("Content-Type", "application/octet-stream")
            setRequestProperty("X-Chunk-Offset", offset.toString())
            setFixedLengthStreamingMode(data.size)
            outputStream.use { it.write(data) }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                error("Chunk upload failed (HTTP $code): $err")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
