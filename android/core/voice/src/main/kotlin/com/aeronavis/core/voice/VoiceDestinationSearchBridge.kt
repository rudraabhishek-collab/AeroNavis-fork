package com.aeronavis.core.voice

import org.aeronavis.maps.search.SearchSession

sealed interface VoiceSearchOutcome {
    data class ReadyForConfirmation(val transcript: String, val languageCode: String) : VoiceSearchOutcome
    data class SearchSubmitted(val confirmedQuery: String, val revision: Long) : VoiceSearchOutcome
    data class Rejected(val reason: RejectionReason, val message: String) : VoiceSearchOutcome
}

/**
 * Wires Saaras speech-to-text transcription and user confirmation into `:core:maps:search`.
 */
class VoiceDestinationSearchBridge(
    private val transcribeClient: SaarasTranscribeClient,
    private val coordinator: VoiceNavigationCoordinator,
    private val submitSearch: (String) -> Long
) {
    constructor(
        transcribeClient: SaarasTranscribeClient,
        coordinator: VoiceNavigationCoordinator,
        searchSession: SearchSession
    ) : this(transcribeClient, coordinator, searchSession::submit)

    fun transcribeForConfirmation(
        audioBytes: ByteArray,
        language: VoiceLanguage
    ): VoiceSearchOutcome {
        return when (val result = transcribeClient.transcribe(audioBytes, language)) {
            is TranscribeResult.Success -> {
                val validated = SaarasTranscribeClient.normalizeAndValidateTranscript(
                    coordinator.confirmTranscriptForSearch(result.transcript)
                )
                if (validated == null) {
                    VoiceSearchOutcome.Rejected(
                        RejectionReason.EMPTY_OR_UNCLEAR_TRANSCRIPT,
                        "Transcript was empty or unclear."
                    )
                } else {
                    VoiceSearchOutcome.ReadyForConfirmation(validated, result.languageCode)
                }
            }
            is TranscribeResult.Rejected -> VoiceSearchOutcome.Rejected(result.reason, result.detail)
        }
    }

    fun confirmAndSearch(transcript: String?): VoiceSearchOutcome {
        val coordinated = coordinator.confirmTranscriptForSearch(transcript)
        val validated = SaarasTranscribeClient.normalizeAndValidateTranscript(coordinated)
            ?: return VoiceSearchOutcome.Rejected(
                RejectionReason.EMPTY_OR_UNCLEAR_TRANSCRIPT,
                "Cannot search with an empty or unclear transcript."
            )

        val revision = submitSearch(validated)
        return VoiceSearchOutcome.SearchSubmitted(confirmedQuery = validated, revision = revision)
    }
}
