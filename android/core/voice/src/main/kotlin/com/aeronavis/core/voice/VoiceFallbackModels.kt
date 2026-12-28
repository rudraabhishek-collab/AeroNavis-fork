package com.aeronavis.core.voice

import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

enum class VoiceService {
    SAARAS_STT,
    MAYURA_TRANSLATE,
    BULBUL_TTS,
    ANDROID_NATIVE_TTS
}

enum class VoiceErrorCode {
    NONE,
    OFFLINE,
    TIMEOUT,
    RATE_LIMITED,
    SERVER_ERROR,
    CLIENT_ERROR,
    INVALID_RESPONSE,
    GATEWAY_UNAVAILABLE,
    CIRCUIT_OPEN,
    EMPTY_OR_INVALID_INPUT,
    NATIVE_TTS_UNAVAILABLE,
    NATIVE_TTS_ERROR
}

/**
 * Redacted fallback status event. Contains no raw audio, transcripts,
 * coordinates, or API credentials.
 */
data class VoiceFallbackEvent(
    val timestampMs: Long,
    val service: VoiceService,
    val errorCode: VoiceErrorCode,
    val selectedBackend: VoicePlaybackBackend,
    val circuitOpen: Boolean,
    val consecutiveFailures: Int,
    val userMessage: String
)

fun interface NativeTtsSpeaker {
    /** Returns true if speech playback was accepted; false if voice pack or engine failed. */
    fun speak(text: String, language: VoiceLanguage): Boolean
}

data class VoiceGuidanceStepResult(
    val translation: TranslationResult,
    val announcement: VoiceAnnouncement?,
    val fallbackEvent: VoiceFallbackEvent?,
    val networkCallsMade: Int
)

/**
 * Lightweight per-service circuit breaker so airplane mode or proxy outages
 * never stall turn-by-turn maneuvers with repeated network timeouts.
 */
class VoiceCircuitBreaker(
    private val failureThreshold: Int = 2,
    private val cooldownMs: Long = 30_000L,
    private val clockMs: () -> Long = System::currentTimeMillis
) {
    init {
        require(failureThreshold > 0) { "failureThreshold must be positive" }
        require(cooldownMs >= 0L) { "cooldownMs must be non-negative" }
    }

    private var failures: Int = 0
    private var openUntilMs: Long = 0L

    @Synchronized
    fun allowRequest(): Boolean {
        if (failures < failureThreshold) return true
        return clockMs() >= openUntilMs
    }

    @Synchronized
    fun isOpen(): Boolean = failures >= failureThreshold && clockMs() < openUntilMs

    @Synchronized
    fun consecutiveFailures(): Int = failures

    @Synchronized
    fun recordSuccess() {
        failures = 0
        openUntilMs = 0L
    }

    @Synchronized
    fun recordFailure(): Boolean {
        failures++
        if (failures >= failureThreshold) {
            openUntilMs = clockMs() + cooldownMs
            return true
        }
        return false
    }

    @Synchronized
    fun reset() {
        failures = 0
        openUntilMs = 0L
    }
}

object VoiceErrorClassifier {
    fun fromThrowable(error: Throwable): VoiceErrorCode = when (error) {
        is SocketTimeoutException, is InterruptedIOException -> VoiceErrorCode.TIMEOUT
        is UnknownHostException, is ConnectException, is IOException -> VoiceErrorCode.OFFLINE
        is IllegalArgumentException -> VoiceErrorCode.EMPTY_OR_INVALID_INPUT
        else -> VoiceErrorCode.SERVER_ERROR
    }

    fun fromHttpStatus(statusCode: Int): VoiceErrorCode = when (statusCode) {
        429 -> VoiceErrorCode.RATE_LIMITED
        in 400..499 -> VoiceErrorCode.CLIENT_ERROR
        in 500..599 -> VoiceErrorCode.SERVER_ERROR
        else -> VoiceErrorCode.NONE
    }

    fun messageFor(service: VoiceService, code: VoiceErrorCode, backend: VoicePlaybackBackend): String {
        val fallbackLabel = when (backend) {
            VoicePlaybackBackend.ANDROID_NATIVE_TTS -> "Using device voice guidance."
            VoicePlaybackBackend.TEXT_ONLY_FALLBACK -> "Showing on-screen text guidance."
            VoicePlaybackBackend.SARVAM_BULBUL -> "Voice guidance active."
        }
        val reason = when (code) {
            VoiceErrorCode.OFFLINE -> "Offline — online voice unavailable."
            VoiceErrorCode.TIMEOUT -> "Online voice timed out."
            VoiceErrorCode.RATE_LIMITED -> "Online voice temporarily busy."
            VoiceErrorCode.SERVER_ERROR, VoiceErrorCode.CLIENT_ERROR -> "Online voice returned an error."
            VoiceErrorCode.INVALID_RESPONSE -> "Online voice returned invalid data."
            VoiceErrorCode.GATEWAY_UNAVAILABLE -> "Online voice is not configured."
            VoiceErrorCode.CIRCUIT_OPEN -> "Online voice paused temporarily."
            VoiceErrorCode.EMPTY_OR_INVALID_INPUT -> "Could not process voice input."
            VoiceErrorCode.NATIVE_TTS_UNAVAILABLE -> "Device voice unavailable."
            VoiceErrorCode.NATIVE_TTS_ERROR -> "Device voice playback failed."
            VoiceErrorCode.NONE -> return fallbackLabel
        }
        return if (service == VoiceService.SAARAS_STT) {
            "$reason Type your destination to search offline."
        } else {
            "$reason $fallbackLabel"
        }
    }
}
