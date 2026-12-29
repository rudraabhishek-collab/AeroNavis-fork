package com.aeronavis.core.voice

import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID

enum class RejectionReason {
    EMPTY_AUDIO,
    EMPTY_OR_UNCLEAR_TRANSCRIPT,
    OFFLINE_OR_UNREACHABLE,
    HTTP_ERROR
}

sealed interface TranscribeResult {
    data class Success(val transcript: String, val languageCode: String) : TranscribeResult
    data class Rejected(val reason: RejectionReason, val detail: String) : TranscribeResult
}

data class MultipartHttpResponse(
    val statusCode: Int,
    val body: String
)

interface MultipartHttpTransport {
    fun postMultipart(
        url: String,
        fields: Map<String, String>,
        fileFieldName: String,
        fileName: String,
        contentType: String,
        fileBytes: ByteArray,
        timeoutMs: Int
    ): MultipartHttpResponse
}

class HttpUrlConnectionMultipartTransport : MultipartHttpTransport {
    override fun postMultipart(
        url: String,
        fields: Map<String, String>,
        fileFieldName: String,
        fileName: String,
        contentType: String,
        fileBytes: ByteArray,
        timeoutMs: Int
    ): MultipartHttpResponse {
        val boundary = "----AeroNavisBoundary${UUID.randomUUID()}"
        val connection = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            requestMethod = "POST"
            doOutput = true
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        }

        try {
            val payload = ByteArrayOutputStream()
            DataOutputStream(payload).use { out ->
                for ((name, value) in fields) {
                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
                    out.write(value.toByteArray(Charsets.UTF_8))
                    out.writeBytes("\r\n")
                }
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"$fileFieldName\"; filename=\"$fileName\"\r\n")
                out.writeBytes("Content-Type: $contentType\r\n\r\n")
                out.write(fileBytes)
                out.writeBytes("\r\n--$boundary--\r\n")
            }

            connection.outputStream.use { it.write(payload.toByteArray()) }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            return MultipartHttpResponse(statusCode = status, body = body)
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * Client for `POST /api/v1/voice/transcribe` backed by Saaras (`saaras:v4`).
 * Rejects empty audio and empty/unclear transcripts before search submission.
 */
class SaarasTranscribeClient(
    baseUrl: String,
    private val transport: MultipartHttpTransport = HttpUrlConnectionMultipartTransport(),
    private val timeoutMs: Int = 15_000
) {
    init {
        val uri = java.net.URI(baseUrl)
        require(uri.scheme == "https" && uri.host != null && uri.userInfo == null &&
            uri.query == null && uri.fragment == null && uri.path in listOf("", "/"))
    }

    private val endpointUrl = "${baseUrl.trimEnd('/')}/api/v1/voice/transcribe"

    fun transcribe(
        audioBytes: ByteArray,
        language: VoiceLanguage,
        contentType: String = "audio/wav"
    ): TranscribeResult {
        if (audioBytes.isEmpty()) {
            return TranscribeResult.Rejected(RejectionReason.EMPTY_AUDIO, "Audio recording is empty.")
        }

        val response = try {
            transport.postMultipart(
                url = endpointUrl,
                fields = mapOf("language_code" to language.code),
                fileFieldName = "file",
                fileName = "voice_query.wav",
                contentType = contentType,
                fileBytes = audioBytes,
                timeoutMs = timeoutMs
            )
        } catch (ex: Exception) {
            return TranscribeResult.Rejected(
                RejectionReason.OFFLINE_OR_UNREACHABLE,
                "Speech service is unreachable."
            )
        }

        if (response.statusCode !in 200..299) {
            return TranscribeResult.Rejected(
                RejectionReason.HTTP_ERROR,
                "Speech service returned HTTP ${response.statusCode}."
            )
        }

        val parsed = runCatching { JsonParser.parseString(response.body).asJsonObject }.getOrNull()
            ?: return TranscribeResult.Rejected(
                RejectionReason.EMPTY_OR_UNCLEAR_TRANSCRIPT,
                "Invalid transcription response."
            )

        val rawTranscript = parsed.get("transcript")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        val cleaned = normalizeAndValidateTranscript(rawTranscript)
            ?: return TranscribeResult.Rejected(
                RejectionReason.EMPTY_OR_UNCLEAR_TRANSCRIPT,
                "Transcript was empty or unclear. Please try speaking again or type your destination."
            )

        val returnedLang = parsed.get("language_code")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        if (returnedLang != language.code) return TranscribeResult.Rejected(
            RejectionReason.EMPTY_OR_UNCLEAR_TRANSCRIPT, "Unexpected transcription language.")
        return TranscribeResult.Success(transcript = cleaned, languageCode = returnedLang)
    }

    companion object {
        private val UNCLEAR_TOKENS = setOf("...", "?", "[unclear]", "(unclear)", "<unk>", "inaudible")

        fun normalizeAndValidateTranscript(raw: String?): String? {
            val trimmed = raw?.trim()?.replace(Regex("\\s+"), " ") ?: return null
            if (trimmed.isEmpty()) return null
            if (trimmed.lowercase() in UNCLEAR_TOKENS) return null
            val letterOrDigitCount = trimmed.count { it.isLetterOrDigit() }
            if (letterOrDigitCount < 2) return null
            return trimmed
        }
    }
}
