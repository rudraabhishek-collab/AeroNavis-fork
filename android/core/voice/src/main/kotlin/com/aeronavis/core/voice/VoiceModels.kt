package com.aeronavis.core.voice

enum class VoiceLanguage(val code: String, val displayName: String) {
    EN_IN("en-IN", "English (India)"),
    HI_IN("hi-IN", "Hindi"),
    BN_IN("bn-IN", "Bengali"),
    GU_IN("gu-IN", "Gujarati"),
    KN_IN("kn-IN", "Kannada"),
    ML_IN("ml-IN", "Malayalam"),
    MR_IN("mr-IN", "Marathi"),
    OD_IN("od-IN", "Odia"),
    PA_IN("pa-IN", "Punjabi"),
    TA_IN("ta-IN", "Tamil"),
    TE_IN("te-IN", "Telugu")
}

enum class VoicePlaybackBackend {
    SARVAM_BULBUL,
    ANDROID_NATIVE_TTS,
    TEXT_ONLY_FALLBACK
}

data class TranslationResult(
    val originalText: String,
    val translatedText: String,
    val targetLanguage: VoiceLanguage,
    val usedFallback: Boolean
)

data class VoiceAnnouncement(
    val stepId: String,
    val textToSpeak: String,
    val backend: VoicePlaybackBackend,
    val muted: Boolean
)

fun interface InstructionTranslator {
    /** Blocking call. The caller owns background dispatch and fallback. */
    fun translate(text: String, targetLanguage: VoiceLanguage): String?
}

interface SarvamVoiceGateway : InstructionTranslator {
    fun transcribe(audioBytes: ByteArray, language: VoiceLanguage): String?
    fun synthesize(text: String, targetLanguage: VoiceLanguage): ByteArray?
}
