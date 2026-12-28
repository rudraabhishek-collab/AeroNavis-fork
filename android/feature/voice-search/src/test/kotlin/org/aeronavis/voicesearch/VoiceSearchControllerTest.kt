package org.aeronavis.voicesearch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VoiceSearchControllerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `eleven languages supported and language preference persists locally across restarts`() {
        assertEquals(11, VoiceLanguageOption.entries.size)

        val prefFile = tempFolder.newFile("voice_prefs.properties")
        prefFile.delete()
        val store = FileVoiceLanguagePreferenceStore(prefFile)
        val firstController = VoiceSearchController(
            preferenceStore = store,
            transcriber = { _, _ -> VoiceTranscriptionOutcome.Success("unused") },
            submitSearch = { 1L }
        )

        assertEquals(VoiceLanguageOption.EN_IN, firstController.uiState.selectedLanguage)
        firstController.onSelectLanguage(VoiceLanguageOption.TA_IN)
        assertEquals(VoiceLanguageOption.TA_IN, firstController.uiState.selectedLanguage)

        val restartedController = VoiceSearchController(
            preferenceStore = FileVoiceLanguagePreferenceStore(prefFile),
            transcriber = { _, _ -> VoiceTranscriptionOutcome.Success("unused") },
            submitSearch = { 1L }
        )
        assertEquals(VoiceLanguageOption.TA_IN, restartedController.uiState.selectedLanguage)
    }

    @Test
    fun `mic permission denial is handled gracefully and allows manual typing`() {
        val store = FileVoiceLanguagePreferenceStore(tempFolder.newFile("prefs2.properties").apply { delete() })
        val submitted = mutableListOf<String>()
        val controller = VoiceSearchController(
            preferenceStore = store,
            transcriber = { _, _ -> VoiceTranscriptionOutcome.Success("unused") },
            submitSearch = { q ->
                submitted.add(q)
                10L
            }
        )

        val retryDenied = controller.onMicPressed { MicPermissionState.DENIED_CAN_RETRY }
        assertEquals(MicPermissionState.DENIED_CAN_RETRY, retryDenied.micPermission)
        assertEquals(RecordingState.IDLE, retryDenied.recordingState)
        assertTrue(retryDenied.statusMessage!!.contains("Microphone permission"))

        val permDenied = controller.onMicPressed { MicPermissionState.PERMANENTLY_DENIED }
        assertEquals(MicPermissionState.PERMANENTLY_DENIED, permDenied.micPermission)
        assertEquals(RecordingState.IDLE, permDenied.recordingState)

        // Subsequent tap when permanently denied does not re-prompt or enter recording
        var rePrompted = false
        val afterPermDenied = controller.onMicPressed {
            rePrompted = true
            MicPermissionState.GRANTED
        }
        assertEquals(false, rePrompted)
        assertEquals(RecordingState.IDLE, afterPermDenied.recordingState)

        // Manual typing still works
        controller.onTranscriptChanged("Connaught Place")
        val result = controller.submitTranscript()
        assertEquals("Connaught Place", result.lastSubmittedQuery)
        assertEquals(listOf("Connaught Place"), submitted)
    }

    @Test
    fun `recording transcribes editable transcript and submits edited query`() {
        val store = FileVoiceLanguagePreferenceStore(tempFolder.newFile("prefs3.properties").apply { delete() })
        val submitted = mutableListOf<String>()
        var requestedLang: VoiceLanguageOption? = null
        val controller = VoiceSearchController(
            preferenceStore = store,
            transcriber = { _, lang ->
                requestedLang = lang
                VoiceTranscriptionOutcome.Success("India Gate")
            },
            submitSearch = { q ->
                submitted.add(q)
                7L
            }
        )

        controller.onSelectLanguage(VoiceLanguageOption.HI_IN)
        val recording = controller.onMicPressed { MicPermissionState.GRANTED }
        assertEquals(RecordingState.RECORDING, recording.recordingState)

        val ready = controller.stopRecordingAndTranscribe(byteArrayOf(1, 2, 3))
        assertEquals(VoiceLanguageOption.HI_IN, requestedLang)
        assertEquals(RecordingState.READY_TO_EDIT, ready.recordingState)
        assertEquals("India Gate", ready.editableTranscript)

        controller.onTranscriptChanged("India Gate Circle")
        val done = controller.submitTranscript()
        assertEquals(RecordingState.IDLE, done.recordingState)
        assertEquals("India Gate Circle", done.lastSubmittedQuery)
        assertEquals(7L, done.lastSearchRevision)
        assertEquals(listOf("India Gate Circle"), submitted)
    }

    @Test
    fun `transcription failure sets error state and blocks empty submission`() {
        val store = FileVoiceLanguagePreferenceStore(tempFolder.newFile("prefs4.properties").apply { delete() })
        val submitted = mutableListOf<String>()
        val controller = VoiceSearchController(
            preferenceStore = store,
            transcriber = { _, _ -> VoiceTranscriptionOutcome.Failure("Offline: voice search unavailable") },
            submitSearch = { q ->
                submitted.add(q)
                1L
            },
            initialPermissionState = MicPermissionState.GRANTED
        )

        controller.onMicPressed { MicPermissionState.GRANTED }
        val failed = controller.stopRecordingAndTranscribe(byteArrayOf(1, 2))
        assertEquals(RecordingState.ERROR, failed.recordingState)
        assertEquals("Offline: voice search unavailable", failed.statusMessage)

        val rejectedSubmit = controller.submitTranscript()
        assertEquals(RecordingState.ERROR, rejectedSubmit.recordingState)
        assertNull(rejectedSubmit.lastSubmittedQuery)
        assertTrue(submitted.isEmpty())
    }
}
