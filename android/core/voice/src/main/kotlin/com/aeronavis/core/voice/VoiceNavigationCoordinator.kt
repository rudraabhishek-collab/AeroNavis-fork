package com.aeronavis.core.voice

import java.util.ArrayDeque
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates optional Sarvam AI voice assistance (Saaras, Mayura, Bulbul)
 * with strict offline-first fallback to native TTS or text-only guidance.
 *
 * Airplane mode, proxy outages, timeouts, and native TTS failures never throw
 * or block navigation maps, routing, or fusion.
 */
class VoiceNavigationCoordinator(
    private val gateway: SarvamVoiceGateway?,
    nativeTtsAvailable: Boolean = true,
    private val translator: InstructionTranslator? = gateway,
    private val nativeTtsSpeaker: NativeTtsSpeaker? = null,
    private val clockMs: () -> Long = System::currentTimeMillis,
    circuitBreakerThreshold: Int = 2,
    circuitBreakerCooldownMs: Long = 30_000L,
    private val maxFallbackHistory: Int = 50,
    private val onFallbackEvent: ((VoiceFallbackEvent) -> Unit)? = null
) {
    private val translationCache = ConcurrentHashMap<Pair<String, VoiceLanguage>, String?>()
    private val fallbackHistory = ArrayDeque<VoiceFallbackEvent>(maxFallbackHistory)
    private val sttBreaker = VoiceCircuitBreaker(circuitBreakerThreshold, circuitBreakerCooldownMs, clockMs)
    private val translateBreaker = VoiceCircuitBreaker(circuitBreakerThreshold, circuitBreakerCooldownMs, clockMs)
    private val ttsBreaker = VoiceCircuitBreaker(circuitBreakerThreshold, circuitBreakerCooldownMs, clockMs)

    private var lastAnnouncedStepId: String? = null
    @Volatile var nativeTtsAvailable: Boolean = nativeTtsAvailable
    @Volatile var isMuted: Boolean = false
    @Volatile var lastFallbackEvent: VoiceFallbackEvent? = null
        private set

    fun isSarvamCircuitOpen(service: VoiceService): Boolean = when (service) {
        VoiceService.SAARAS_STT -> sttBreaker.isOpen()
        VoiceService.MAYURA_TRANSLATE -> translateBreaker.isOpen()
        VoiceService.BULBUL_TTS -> ttsBreaker.isOpen()
        VoiceService.ANDROID_NATIVE_TTS -> false
    }

    /** Clears cooldowns (for example when connectivity is restored). */
    fun resetCircuits() {
        sttBreaker.reset()
        translateBreaker.reset()
        ttsBreaker.reset()
    }

    @Synchronized
    fun recentFallbackEvents(): List<VoiceFallbackEvent> = fallbackHistory.toList()

    fun translateInstruction(
        originalText: String,
        targetLanguage: VoiceLanguage,
        isOnline: Boolean
    ): TranslationResult = translateInstructionInternal(originalText, targetLanguage, isOnline).first

    private fun translateInstructionInternal(
        originalText: String,
        targetLanguage: VoiceLanguage,
        isOnline: Boolean
    ): Pair<TranslationResult, Int> {
        val english = targetLanguage == VoiceLanguage.EN_IN
        val original = TranslationResult(originalText, originalText, targetLanguage, usedFallback = !english)
        if (english || originalText.isBlank() || originalText.codePointCount(0, originalText.length) > 1000) {
            return original to 0
        }

        val cacheKey = originalText to targetLanguage
        // Reuse previously cached translation locally even in airplane mode.
        translationCache[cacheKey]?.let { cached ->
            return TranslationResult(originalText, cached, targetLanguage, usedFallback = false) to 0
        }

        val preferredBackend = if (nativeTtsAvailable) {
            VoicePlaybackBackend.ANDROID_NATIVE_TTS
        } else {
            VoicePlaybackBackend.TEXT_ONLY_FALLBACK
        }

        if (!isOnline) {
            recordFallback(VoiceService.MAYURA_TRANSLATE, VoiceErrorCode.OFFLINE, preferredBackend, translateBreaker)
            return original to 0
        }
        if (translator == null) {
            recordFallback(VoiceService.MAYURA_TRANSLATE, VoiceErrorCode.GATEWAY_UNAVAILABLE, preferredBackend, translateBreaker)
            return original to 0
        }
        if (!translateBreaker.allowRequest()) {
            recordFallback(VoiceService.MAYURA_TRANSLATE, VoiceErrorCode.CIRCUIT_OPEN, preferredBackend, translateBreaker)
            return original to 0
        }

        var errorCode = VoiceErrorCode.NONE
        val translated = try {
            translationCache.computeIfAbsent(cacheKey) {
                translator.translate(originalText, targetLanguage)?.trim()
                    ?.takeIf { it.isNotEmpty() && it != originalText.trim() }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (ex: Exception) {
            errorCode = VoiceErrorClassifier.fromThrowable(ex)
            null
        }

        if (translated == null) {
            if (errorCode == VoiceErrorCode.NONE) errorCode = VoiceErrorCode.INVALID_RESPONSE
            translateBreaker.recordFailure()
            recordFallback(VoiceService.MAYURA_TRANSLATE, errorCode, preferredBackend, translateBreaker)
            return original to 1
        }

        translateBreaker.recordSuccess()
        return TranslationResult(originalText, translated, targetLanguage, usedFallback = false) to 1
    }

    fun prepareAnnouncement(
        stepId: String,
        text: String,
        targetLanguage: VoiceLanguage,
        isOnline: Boolean
    ): VoiceAnnouncement? = prepareAnnouncementInternal(stepId, text, targetLanguage, isOnline).first

    private fun prepareAnnouncementInternal(
        stepId: String,
        text: String,
        targetLanguage: VoiceLanguage,
        isOnline: Boolean
    ): Pair<VoiceAnnouncement?, Int> {
        if (stepId == lastAnnouncedStepId) return null to 0
        lastAnnouncedStepId = stepId

        if (isMuted) {
            return VoiceAnnouncement(stepId, text, VoicePlaybackBackend.TEXT_ONLY_FALLBACK, muted = true) to 0
        }

        var networkCalls = 0
        var bulbulError: VoiceErrorCode? = null
        val bulbulAudio: ByteArray? = when {
            !isOnline -> {
                bulbulError = VoiceErrorCode.OFFLINE
                null
            }
            gateway == null -> {
                bulbulError = VoiceErrorCode.GATEWAY_UNAVAILABLE
                null
            }
            !ttsBreaker.allowRequest() -> {
                bulbulError = VoiceErrorCode.CIRCUIT_OPEN
                null
            }
            else -> {
                networkCalls = 1
                try {
                    val audio = gateway.synthesize(text, targetLanguage)
                    if (audio != null && audio.isNotEmpty()) {
                        ttsBreaker.recordSuccess()
                        audio
                    } else {
                        bulbulError = VoiceErrorCode.INVALID_RESPONSE
                        ttsBreaker.recordFailure()
                        null
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (ex: Exception) {
                    bulbulError = VoiceErrorClassifier.fromThrowable(ex)
                    ttsBreaker.recordFailure()
                    null
                }
            }
        }

        if (bulbulAudio != null) {
            return VoiceAnnouncement(stepId, text, VoicePlaybackBackend.SARVAM_BULBUL, muted = false) to networkCalls
        }

        val backend = selectOfflinePlaybackBackend(text, targetLanguage)
        if (bulbulError != null && bulbulError != VoiceErrorCode.NONE) {
            recordFallback(VoiceService.BULBUL_TTS, bulbulError, backend, ttsBreaker)
        }
        return VoiceAnnouncement(stepId, text, backend, muted = false) to networkCalls
    }

    /**
     * Full offline-first turn guidance step: translates (using local cache first),
     * selects Bulbul / native TTS / text-only backend, and never throws.
     */
    fun handleGuidanceStep(
        stepId: String,
        originalText: String,
        targetLanguage: VoiceLanguage,
        isOnline: Boolean
    ): VoiceGuidanceStepResult {
        val before = lastFallbackEvent
        val (translation, translateCalls) = translateInstructionInternal(originalText, targetLanguage, isOnline)
        val (announcement, ttsCalls) = prepareAnnouncementInternal(stepId, translation.translatedText, targetLanguage, isOnline)
        val newEvent = lastFallbackEvent?.takeIf { it !== before }
        return VoiceGuidanceStepResult(
            translation = translation,
            announcement = announcement,
            fallbackEvent = newEvent,
            networkCallsMade = translateCalls + ttsCalls
        )
    }

    /**
     * Safe STT wrapper that short-circuits immediately in airplane mode or while
     * the circuit breaker is open so manual offline search stays unobstructed.
     */
    fun transcribeSafely(
        audioBytes: ByteArray,
        language: VoiceLanguage,
        isOnline: Boolean
    ): TranscribeResult {
        if (audioBytes.isEmpty()) {
            return TranscribeResult.Rejected(RejectionReason.EMPTY_AUDIO, "Audio recording is empty.")
        }
        if (!isOnline) {
            recordFallback(VoiceService.SAARAS_STT, VoiceErrorCode.OFFLINE, VoicePlaybackBackend.TEXT_ONLY_FALLBACK, sttBreaker)
            return TranscribeResult.Rejected(
                RejectionReason.OFFLINE_OR_UNREACHABLE,
                VoiceErrorClassifier.messageFor(VoiceService.SAARAS_STT, VoiceErrorCode.OFFLINE, VoicePlaybackBackend.TEXT_ONLY_FALLBACK)
            )
        }
        if (gateway == null) {
            recordFallback(VoiceService.SAARAS_STT, VoiceErrorCode.GATEWAY_UNAVAILABLE, VoicePlaybackBackend.TEXT_ONLY_FALLBACK, sttBreaker)
            return TranscribeResult.Rejected(
                RejectionReason.OFFLINE_OR_UNREACHABLE,
                VoiceErrorClassifier.messageFor(VoiceService.SAARAS_STT, VoiceErrorCode.GATEWAY_UNAVAILABLE, VoicePlaybackBackend.TEXT_ONLY_FALLBACK)
            )
        }
        if (!sttBreaker.allowRequest()) {
            recordFallback(VoiceService.SAARAS_STT, VoiceErrorCode.CIRCUIT_OPEN, VoicePlaybackBackend.TEXT_ONLY_FALLBACK, sttBreaker)
            return TranscribeResult.Rejected(
                RejectionReason.OFFLINE_OR_UNREACHABLE,
                VoiceErrorClassifier.messageFor(VoiceService.SAARAS_STT, VoiceErrorCode.CIRCUIT_OPEN, VoicePlaybackBackend.TEXT_ONLY_FALLBACK)
            )
        }

        return try {
            val raw = gateway.transcribe(audioBytes, language)
            val cleaned = SaarasTranscribeClient.normalizeAndValidateTranscript(raw)
            if (cleaned == null) {
                sttBreaker.recordSuccess() // reachable service, just empty/unclear speech
                TranscribeResult.Rejected(
                    RejectionReason.EMPTY_OR_UNCLEAR_TRANSCRIPT,
                    "Transcript was empty or unclear. Please try speaking again or type your destination."
                )
            } else {
                sttBreaker.recordSuccess()
                TranscribeResult.Success(cleaned, language.code)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (ex: Exception) {
            val code = VoiceErrorClassifier.fromThrowable(ex)
            sttBreaker.recordFailure()
            recordFallback(VoiceService.SAARAS_STT, code, VoicePlaybackBackend.TEXT_ONLY_FALLBACK, sttBreaker)
            TranscribeResult.Rejected(
                RejectionReason.OFFLINE_OR_UNREACHABLE,
                VoiceErrorClassifier.messageFor(VoiceService.SAARAS_STT, code, VoicePlaybackBackend.TEXT_ONLY_FALLBACK)
            )
        }
    }

    fun confirmTranscriptForSearch(rawTranscript: String?): String? {
        val cleaned = rawTranscript?.trim()
        return if (cleaned.isNullOrEmpty()) null else cleaned
    }

    private fun selectOfflinePlaybackBackend(text: String, targetLanguage: VoiceLanguage): VoicePlaybackBackend {
        if (!nativeTtsAvailable) {
            recordFallbackNoBreaker(VoiceService.ANDROID_NATIVE_TTS, VoiceErrorCode.NATIVE_TTS_UNAVAILABLE, VoicePlaybackBackend.TEXT_ONLY_FALLBACK)
            return VoicePlaybackBackend.TEXT_ONLY_FALLBACK
        }
        val speaker = nativeTtsSpeaker ?: return VoicePlaybackBackend.ANDROID_NATIVE_TTS
        val spoke = runCatching { speaker.speak(text, targetLanguage) }.getOrDefault(false)
        return if (spoke) {
            VoicePlaybackBackend.ANDROID_NATIVE_TTS
        } else {
            recordFallbackNoBreaker(VoiceService.ANDROID_NATIVE_TTS, VoiceErrorCode.NATIVE_TTS_ERROR, VoicePlaybackBackend.TEXT_ONLY_FALLBACK)
            VoicePlaybackBackend.TEXT_ONLY_FALLBACK
        }
    }

    private fun recordFallback(
        service: VoiceService,
        code: VoiceErrorCode,
        backend: VoicePlaybackBackend,
        breaker: VoiceCircuitBreaker
    ) {
        val event = VoiceFallbackEvent(
            timestampMs = clockMs(),
            service = service,
            errorCode = code,
            selectedBackend = backend,
            circuitOpen = breaker.isOpen(),
            consecutiveFailures = breaker.consecutiveFailures(),
            userMessage = VoiceErrorClassifier.messageFor(service, code, backend)
        )
        pushFallbackEvent(event)
    }

    private fun recordFallbackNoBreaker(
        service: VoiceService,
        code: VoiceErrorCode,
        backend: VoicePlaybackBackend
    ) {
        val event = VoiceFallbackEvent(
            timestampMs = clockMs(),
            service = service,
            errorCode = code,
            selectedBackend = backend,
            circuitOpen = false,
            consecutiveFailures = 0,
            userMessage = VoiceErrorClassifier.messageFor(service, code, backend)
        )
        pushFallbackEvent(event)
    }

    @Synchronized
    private fun pushFallbackEvent(event: VoiceFallbackEvent) {
        lastFallbackEvent = event
        if (fallbackHistory.size >= maxFallbackHistory) {
            fallbackHistory.removeFirst()
        }
        fallbackHistory.addLast(event)
        onFallbackEvent?.invoke(event)
    }
}
