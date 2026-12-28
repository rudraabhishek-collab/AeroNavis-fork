package org.aeronavis.voicesearch

import java.io.File
import java.util.Properties

enum class VoiceLanguageOption(val code: String, val displayName: String) {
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
    TE_IN("te-IN", "Telugu");

    companion object {
        fun fromCode(code: String?): VoiceLanguageOption =
            entries.firstOrNull { it.code == code } ?: EN_IN
    }
}

enum class MicPermissionState {
    NOT_REQUESTED,
    GRANTED,
    DENIED_CAN_RETRY,
    PERMANENTLY_DENIED
}

enum class RecordingState {
    IDLE,
    RECORDING,
    TRANSCRIBING,
    READY_TO_EDIT,
    ERROR
}

sealed interface VoiceTranscriptionOutcome {
    data class Success(val transcript: String) : VoiceTranscriptionOutcome
    data class Failure(val message: String) : VoiceTranscriptionOutcome
}

fun interface VoiceTranscriber {
    fun transcribe(audioBytes: ByteArray, language: VoiceLanguageOption): VoiceTranscriptionOutcome
}

interface VoiceLanguagePreferenceStore {
    fun loadSelectedLanguage(): VoiceLanguageOption
    fun saveSelectedLanguage(language: VoiceLanguageOption)
}

class FileVoiceLanguagePreferenceStore(
    private val file: File
) : VoiceLanguagePreferenceStore {
    companion object {
        private const val KEY_LANGUAGE = "voice.language.code"
    }

    override fun loadSelectedLanguage(): VoiceLanguageOption {
        if (!file.exists()) return VoiceLanguageOption.EN_IN
        val props = Properties()
        file.inputStream().use { props.load(it) }
        return VoiceLanguageOption.fromCode(props.getProperty(KEY_LANGUAGE))
    }

    override fun saveSelectedLanguage(language: VoiceLanguageOption) {
        file.parentFile?.mkdirs()
        val props = Properties().apply {
            setProperty(KEY_LANGUAGE, language.code)
        }
        file.outputStream().use { props.store(it, "AeroNavis Voice Language Preference") }
    }
}
