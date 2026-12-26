package com.vibra.shared.online

import com.vibra.shared.domain.model.StreamValidationStatus
import io.ktor.client.HttpClient
import io.ktor.client.request.head
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess

data class UrlValidationResult(
    val isValid: Boolean,
    val status: StreamValidationStatus,
    val mimeType: String? = null,
    val contentLength: Long? = null,
    val errorMessage: String? = null
)

class UrlValidator(
    private val httpClient: HttpClient
) {
    private val supportedAudioMimes = setOf(
        "audio/mpeg", "audio/mp3", "audio/mp4", "audio/aac", "audio/x-m4a",
        "audio/wav", "audio/x-wav", "audio/ogg", "audio/opus", "audio/flac",
        "audio/webm", "application/ogg", "application/vnd.apple.mpegurl",
        "application/x-mpegurl"
    )

    suspend fun validateAudioUrl(rawUrl: String): UrlValidationResult {
        val url = rawUrl.trim()
        if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
            return UrlValidationResult(
                isValid = false,
                status = StreamValidationStatus.INVALID,
                errorMessage = "URL must start with http:// or https://"
            )
        }

        return runCatching {
            val headResponse = runCatching { httpClient.head(url) }.getOrNull()
            val statusOk = headResponse?.status?.isSuccess() == true
            val contentType: ContentType? = if (statusOk) {
                headResponse?.contentType()
            } else {
                httpClient.prepareGet(url) {
                    header(HttpHeaders.Range, "bytes=0-0")
                }.execute { resp ->
                    if (resp.status.isSuccess()) resp.contentType() else null
                }
            }

            if (contentType == null) {
                return@runCatching UrlValidationResult(
                    isValid = false,
                    status = StreamValidationStatus.UNREACHABLE,
                    errorMessage = "Endpoint did not return a valid audio response"
                )
            }

            val mime = "${contentType.contentType}/${contentType.contentSubtype}".lowercase()
            when {
                mime.startsWith("text/html") || mime.startsWith("application/xhtml") -> {
                    UrlValidationResult(
                        isValid = false,
                        status = StreamValidationStatus.UNSUPPORTED_WEBPAGE,
                        mimeType = mime,
                        errorMessage = "This URL points to a webpage ($mime), not a direct audio stream."
                    )
                }
                mime.startsWith("audio/") || mime in supportedAudioMimes || mime == "application/octet-stream" -> {
                    UrlValidationResult(
                        isValid = true,
                        status = StreamValidationStatus.VALID,
                        mimeType = mime,
                        contentLength = headResponse?.headers?.get(HttpHeaders.ContentLength)?.toLongOrNull()
                    )
                }
                else -> {
                    UrlValidationResult(
                        isValid = false,
                        status = StreamValidationStatus.INVALID,
                        mimeType = mime,
                        errorMessage = "Unsupported content type: $mime"
                    )
                }
            }
        }.getOrElse { err ->
            UrlValidationResult(
                isValid = false,
                status = StreamValidationStatus.UNREACHABLE,
                errorMessage = err.message ?: "Failed to reach URL"
            )
        }
    }
}
