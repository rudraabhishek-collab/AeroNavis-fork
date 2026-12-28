package com.aeronavis.core.voice

import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates optional Sarvam AI voice assistance (Saaras, Mayura, Bulbul)
 * with strict offline-first fallback to native TTS or text-only guidance.
 */
class VoiceNavigationCoordinator(
    private val gateway: SarvamVoiceGateway?,
    private val nativeTtsAvailable: Boolean = true
) {
    private val translationCache = ConcurrentHashMap<Pair<String, VoiceLanguage>, String>()
    private var lastAnnouncedStepId: String? = null
    var isMuted: Boolean = false

    fun translateInstruction(
        originalText: String,
        targetLanguage: VoiceLanguage,
        isOnline: Boolean
    ): TranslationResult {
        if (targetLanguage == VoiceLanguage.EN_IN || !isOnline || gateway == null) {
            return TranslationResult(originalText, originalText, targetLanguage, usedFallback = targetLanguage != VoiceLanguage.EN_IN)
        }

        val cacheKey = originalText to targetLanguage
        translationCache[cacheKey]?.let { cached ->
            return TranslationResult(originalText, cached, targetLanguage, usedFallback = false)
        }

        val translated = runCatching { gateway?.translate(originalText, targetLanguage) }.getOrNull()
        return if (!translated.isNullOrBlank()) {
            translationCache[cacheKey] = translated
            TranslationResult(originalText, translated, targetLanguage, usedFallback = false)
        } else {
            TranslationResult(originalText, originalText, targetLanguage, usedFallback = true)
        }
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
