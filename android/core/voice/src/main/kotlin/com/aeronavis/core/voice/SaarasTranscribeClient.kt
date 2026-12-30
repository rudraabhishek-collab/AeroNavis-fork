package com.aeronavis.core.voice

import com.google.gson.JsonParser
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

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

/** Keep uploads on the configured gateway and bound both time and decoded reply size. */
class VoiceMultipartTransport(client: OkHttpClient = OkHttpClient()) : MultipartHttpTransport {
    private val http = client.newBuilder().followRedirects(false).retryOnConnectionFailure(false).build()

    override fun postMultipart(
        url: String,
        fields: Map<String, String>,
        fileFieldName: String,
        fileName: String,
        contentType: String,
        fileBytes: ByteArray,
        timeoutMs: Int
    ): MultipartHttpResponse {
        require(timeoutMs > 0)
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
        fields.forEach { (name, value) -> form.addFormDataPart(name, value) }
        form.addFormDataPart(fileFieldName, fileName, fileBytes.toRequestBody(contentType.toMediaType()))
        val request = Request.Builder().url(url).header("Cache-Control", "no-store")
            .post(form.build()).build()
        require(request.url.isHttps)
        val call = http.newCall(request)
        call.timeout().timeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        call.execute().use { response ->
            val body = response.body
            if (response.code != 200 || body == null || body.source().request(65_537L)) {
                return MultipartHttpResponse(response.code, "")
            }
            return MultipartHttpResponse(response.code, body.string())
        }
    }
}

/**
 * Client for `POST /api/v1/voice/transcribe` backed by Saaras (`saaras:v4`).
 * Rejects empty audio and empty/unclear transcripts before search submission.
 */
class SaarasTranscribeClient(
    baseUrl: String,
    private val transport: MultipartHttpTransport = VoiceMultipartTransport(),
    private val timeoutMs: Int = 15_000
) {
    init {
        require(timeoutMs > 0)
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
