package com.aeronavis.core.voice

import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates optional Sarvam AI voice assistance (Saaras, Mayura, Bulbul)
 * with strict offline-first fallback to native TTS or text-only guidance.
 */
class VoiceNavigationCoordinator(
    private val gateway: SarvamVoiceGateway?,
    private val nativeTtsAvailable: Boolean = true,
    private val translator: InstructionTranslator? = gateway
) {
    private val translationCache = ConcurrentHashMap<Pair<String, VoiceLanguage>, String?>()
    private var lastAnnouncedStepId: String? = null
    var isMuted: Boolean = false

    fun translateInstruction(
        originalText: String,
        targetLanguage: VoiceLanguage,
        isOnline: Boolean
    ): TranslationResult {
        val english = targetLanguage == VoiceLanguage.EN_IN
        val original = TranslationResult(originalText, originalText, targetLanguage, usedFallback = !english)
        if (english || !isOnline || translator == null || originalText.isBlank() ||
            originalText.codePointCount(0, originalText.length) > 1000) return original

        // Coalesce simultaneous requests. A null result leaves the key available for a retry.
        val translated = try {
            translationCache.computeIfAbsent(originalText to targetLanguage) {
                translator.translate(originalText, targetLanguage)?.trim()
                    ?.takeIf { it.isNotEmpty() && it != originalText.trim() }
            }
        } catch (cancelled: java.util.concurrent.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return original
        return TranslationResult(originalText, translated, targetLanguage, usedFallback = false)
    }

    fun prepareAnnouncement(
        stepId: String,
        text: String,
        targetLanguage: VoiceLanguage,
        isOnline: Boolean
    ): VoiceAnnouncement? {
        if (stepId == lastAnnouncedStepId) return null
        lastAnnouncedStepId = stepId

        if (isMuted) {
            return VoiceAnnouncement(stepId, text, VoicePlaybackBackend.TEXT_ONLY_FALLBACK, muted = true)
        }

        val bulbulAudio = if (isOnline) {
            runCatching { gateway?.synthesize(text, targetLanguage) }.getOrNull()
        } else {
            null
        }

        val backend = when {
            bulbulAudio != null && bulbulAudio.isNotEmpty() -> VoicePlaybackBackend.SARVAM_BULBUL
            nativeTtsAvailable -> VoicePlaybackBackend.ANDROID_NATIVE_TTS
            else -> VoicePlaybackBackend.TEXT_ONLY_FALLBACK
        }
        return VoiceAnnouncement(stepId, text, backend, muted = false)
    }

    fun confirmTranscriptForSearch(rawTranscript: String?): String? {
        val cleaned = rawTranscript?.trim()
        return if (cleaned.isNullOrEmpty()) null else cleaned
    }
}
