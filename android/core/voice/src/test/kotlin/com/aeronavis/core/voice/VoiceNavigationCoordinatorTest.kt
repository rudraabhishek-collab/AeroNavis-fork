package com.aeronavis.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceNavigationCoordinatorTest {

    private class FakeGateway : SarvamVoiceGateway {
        var translateCalls = 0
        override fun transcribe(audioBytes: ByteArray, language: VoiceLanguage): String = "petrol pump"
        override fun translate(text: String, targetLanguage: VoiceLanguage): String {
            translateCalls++
            return "200 मीटर बाद बाएं मुड़ें"
        }
        override fun synthesize(text: String, targetLanguage: VoiceLanguage): ByteArray = byteArrayOf(1, 2, 3)
    }

    @Test
    fun `translation caches identical instructions and falls back offline`() {
        val gw = FakeGateway()
        val coord = VoiceNavigationCoordinator(gw)

        val first = coord.translateInstruction("Turn left in 200 meters", VoiceLanguage.HI_IN, isOnline = true)
        val second = coord.translateInstruction("Turn left in 200 meters", VoiceLanguage.HI_IN, isOnline = true)
        assertFalse(first.usedFallback)
        assertEquals(1, gw.translateCalls)
        assertEquals(first.translatedText, second.translatedText)

        val offline = coord.translateInstruction("Turn right", VoiceLanguage.HI_IN, isOnline = false)
        assertTrue(offline.usedFallback)
        assertEquals("Turn right", offline.translatedText)
    }

    @Test
    fun `prevents duplicate announcements and falls back to native TTS offline`() {
        val coord = VoiceNavigationCoordinator(FakeGateway(), nativeTtsAvailable = true)
        val a1 = coord.prepareAnnouncement("step-1", "Turn left", VoiceLanguage.HI_IN, isOnline = false)
        val dup = coord.prepareAnnouncement("step-1", "Turn left", VoiceLanguage.HI_IN, isOnline = false)

        assertEquals(VoicePlaybackBackend.ANDROID_NATIVE_TTS, a1?.backend)
        assertNull(dup)
    }

    @Test
    fun `empty transcript never triggers destination search`() {
        val coord = VoiceNavigationCoordinator(null)
        assertNull(coord.confirmTranscriptForSearch("   "))
    }
}
