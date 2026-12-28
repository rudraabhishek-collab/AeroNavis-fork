package org.aeronavis.voicesearch

data class VoiceSearchUiState(
    val selectedLanguage: VoiceLanguageOption = VoiceLanguageOption.EN_IN,
    val micPermission: MicPermissionState = MicPermissionState.NOT_REQUESTED,
    val recordingState: RecordingState = RecordingState.IDLE,
    val editableTranscript: String = "",
    val statusMessage: String? = null,
    val lastSubmittedQuery: String? = null,
    val lastSearchRevision: Long? = null
)

/**
 * Coordinates microphone permission, recording state, editable transcript,
 * 11-language local persistence, and destination search submission.
 */
class VoiceSearchController(
    private val preferenceStore: VoiceLanguagePreferenceStore,
    private val transcriber: VoiceTranscriber,
    private val submitSearch: (String) -> Long,
    initialPermissionState: MicPermissionState = MicPermissionState.NOT_REQUESTED
) {
    var uiState: VoiceSearchUiState = VoiceSearchUiState(
        selectedLanguage = preferenceStore.loadSelectedLanguage(),
        micPermission = initialPermissionState
    )
        private set

    fun onSelectLanguage(language: VoiceLanguageOption): VoiceSearchUiState {
        preferenceStore.saveSelectedLanguage(language)
        uiState = uiState.copy(
            selectedLanguage = language,
            statusMessage = "Voice language set to ${language.displayName}."
        )
        return uiState
    }

    fun onMicPressed(requestPermission: () -> MicPermissionState): VoiceSearchUiState {
        val currentPermission = uiState.micPermission
        val resolvedPermission = when (currentPermission) {
            MicPermissionState.GRANTED -> MicPermissionState.GRANTED
            MicPermissionState.PERMANENTLY_DENIED -> MicPermissionState.PERMANENTLY_DENIED
            MicPermissionState.NOT_REQUESTED,
            MicPermissionState.DENIED_CAN_RETRY -> requestPermission()
        }

        return when (resolvedPermission) {
            MicPermissionState.GRANTED -> {
                uiState = uiState.copy(
                    micPermission = MicPermissionState.GRANTED,
                    recordingState = RecordingState.RECORDING,
                    statusMessage = "Listening in ${uiState.selectedLanguage.displayName}..."
                )
                uiState
            }
            MicPermissionState.DENIED_CAN_RETRY -> {
                uiState = uiState.copy(
                    micPermission = MicPermissionState.DENIED_CAN_RETRY,
                    recordingState = RecordingState.IDLE,
                    statusMessage = "Microphone permission is needed for voice search. You can type your destination below or try again."
                )
                uiState
            }
            MicPermissionState.PERMANENTLY_DENIED -> {
                uiState = uiState.copy(
                    micPermission = MicPermissionState.PERMANENTLY_DENIED,
                    recordingState = RecordingState.IDLE,
                    statusMessage = "Microphone permission is disabled in system settings. Type your destination manually or enable mic access in settings."
                )
                uiState
            }
            MicPermissionState.NOT_REQUESTED -> uiState
        }
    }

    fun stopRecordingAndTranscribe(audioBytes: ByteArray): VoiceSearchUiState {
        if (uiState.recordingState != RecordingState.RECORDING) {
            return uiState
        }
        uiState = uiState.copy(recordingState = RecordingState.TRANSCRIBING)

        return when (val outcome = transcriber.transcribe(audioBytes, uiState.selectedLanguage)) {
            is VoiceTranscriptionOutcome.Success -> {
                val cleaned = outcome.transcript.trim()
                if (cleaned.isEmpty()) {
                    uiState = uiState.copy(
                        recordingState = RecordingState.ERROR,
                        statusMessage = "No speech detected. Please try again or type your destination."
                    )
                } else {
                    uiState = uiState.copy(
                        recordingState = RecordingState.READY_TO_EDIT,
                        editableTranscript = cleaned,
                        statusMessage = "Review or edit your destination, then tap Search."
                    )
                }
                uiState
            }
            is VoiceTranscriptionOutcome.Failure -> {
                uiState = uiState.copy(
                    recordingState = RecordingState.ERROR,
                    statusMessage = outcome.message
                )
                uiState
            }
        }
    }

    fun onTranscriptChanged(updatedText: String): VoiceSearchUiState {
        uiState = uiState.copy(
            editableTranscript = updatedText,
            recordingState = if (uiState.recordingState == RecordingState.ERROR && updatedText.isNotBlank()) {
                RecordingState.READY_TO_EDIT
            } else {
                uiState.recordingState
            }
        )
        return uiState
    }

    fun submitTranscript(): VoiceSearchUiState {
        val cleaned = uiState.editableTranscript.trim()
        if (cleaned.length < 2) {
            uiState = uiState.copy(
                recordingState = RecordingState.ERROR,
                statusMessage = "Enter or speak at least 2 characters to search."
            )
            return uiState
        }
        val revision = submitSearch(cleaned)
        uiState = uiState.copy(
            recordingState = RecordingState.IDLE,
            editableTranscript = cleaned,
            lastSubmittedQuery = cleaned,
            lastSearchRevision = revision,
            statusMessage = "Searching for \"$cleaned\"."
        )
        return uiState
    }
}
