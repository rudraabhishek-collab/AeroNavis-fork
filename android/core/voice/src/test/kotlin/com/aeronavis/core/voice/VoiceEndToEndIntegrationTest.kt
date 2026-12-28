package com.aeronavis.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class VoiceEndToEndIntegrationTest {

    private class MockSarvamGateway : SarvamVoiceGateway {
        override fun transcribe(audioBytes: ByteArray, language: VoiceLanguage): String = "petrol pump"
        override fun translate(text: String, targetLanguage: VoiceLanguage): String = "200 मीटर बाद बाएं मुड़ें"
        override fun synthesize(text: String, targetLanguage: VoiceLanguage): ByteArray = byteArrayOf(0x52, 0x49, 0x46, 0x46)
    }

    @Test
    fun `end to end saaras to bulbul flow succeeds online and falls back offline`() {
        val coord = VoiceNavigationCoordinator(MockSarvamGateway(), nativeTtsAvailable = true)

        // 1. Saaras STT -> confirmed search query
        val raw = MockSarvamGateway().transcribe(byteArrayOf(1, 2), VoiceLanguage.HI_IN)
        val confirmed = coord.confirmTranscriptForSearch(raw)
        assertEquals("petrol pump", confirmed)

        // 2. Guidance instruction -> Mayura translation -> Bulbul TTS (online)
        val translated = coord.translateInstruction("Turn left in 200 meters", VoiceLanguage.HI_IN, isOnline = true)
        assertEquals("200 मीटर बाद बाएं मुड़ें", translated.translatedText)

        val announcement = coord.prepareAnnouncement("step-1", translated.translatedText, VoiceLanguage.HI_IN, isOnline = true)
        assertNotNull(announcement)
        assertEquals(VoicePlaybackBackend.SARVAM_BULBUL, announcement!!.backend)

        // 3. Offline fallback keeps guidance working
        val offlineAnnouncement = coord.prepareAnnouncement("step-2", "Continue straight", VoiceLanguage.HI_IN, isOnline = false)
        assertEquals(VoicePlaybackBackend.ANDROID_NATIVE_TTS, offlineAnnouncement?.backend)
    }
}
