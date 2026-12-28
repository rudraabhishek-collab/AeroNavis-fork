package com.aeronavis.core.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class VoiceOfflineFallbackTest {

    private class CountingGateway(
        var transcribeBehavior: () -> String? = { "central park" },
        var translateBehavior: () -> String? = { "200 मीटर बाद बाएं मुड़ें" },
        var synthesizeBehavior: () -> ByteArray? = { byteArrayOf(1, 2, 3, 4) }
    ) : SarvamVoiceGateway {
        var transcribeCalls = 0
        var translateCalls = 0
        var synthesizeCalls = 0

        override fun transcribe(audioBytes: ByteArray, language: VoiceLanguage): String? {
            transcribeCalls++
            return transcribeBehavior()
        }

        override fun translate(text: String, targetLanguage: VoiceLanguage): String? {
            translateCalls++
            return translateBehavior()
        }

        override fun synthesize(text: String, targetLanguage: VoiceLanguage): ByteArray? {
            synthesizeCalls++
            return synthesizeBehavior()
        }
    }

    @Test
    fun `airplane mode makes zero network calls and keeps native TTS guidance active`() {
        val gw = CountingGateway()
        val spoken = mutableListOf<String>()
        val coord = VoiceNavigationCoordinator(
            gateway = gw,
            nativeTtsAvailable = true,
            nativeTtsSpeaker = { text, _ ->
                spoken.add(text)
                true
            }
        )

        val step = coord.handleGuidanceStep("step-1", "Turn left in 200 m", VoiceLanguage.HI_IN, isOnline = false)
        assertEquals(0, step.networkCallsMade)
        assertEquals(0, gw.translateCalls)
        assertEquals(0, gw.synthesizeCalls)
        assertTrue(step.translation.usedFallback)
        assertEquals("Turn left in 200 m", step.translation.translatedText)
        assertEquals(VoicePlaybackBackend.ANDROID_NATIVE_TTS, step.announcement?.backend)
        assertEquals(listOf("Turn left in 200 m"), spoken)
        assertEquals(VoiceErrorCode.OFFLINE, step.fallbackEvent?.errorCode)

        val stt = coord.transcribeSafely(byteArrayOf(1, 2, 3), VoiceLanguage.HI_IN, isOnline = false)
        assertEquals(0, gw.transcribeCalls)
        assertTrue(stt is TranscribeResult.Rejected)
        assertEquals(RejectionReason.OFFLINE_OR_UNREACHABLE, (stt as TranscribeResult.Rejected).reason)
    }

    @Test
    fun `cached translation still works locally in airplane mode`() {
        val gw = CountingGateway()
        val coord = VoiceNavigationCoordinator(gw, nativeTtsAvailable = true)

        val online = coord.handleGuidanceStep("s1", "Turn left", VoiceLanguage.HI_IN, isOnline = true)
        assertEquals(VoicePlaybackBackend.SARVAM_BULBUL, online.announcement?.backend)
        assertEquals(1, gw.translateCalls)

        val offline = coord.handleGuidanceStep("s2", "Turn left", VoiceLanguage.HI_IN, isOnline = false)
        assertEquals(0, offline.networkCallsMade)
        assertFalse(offline.translation.usedFallback)
        assertEquals("200 मीटर बाद बाएं मुड़ें", offline.translation.translatedText)
        assertEquals(VoicePlaybackBackend.ANDROID_NATIVE_TTS, offline.announcement?.backend)
    }

    @Test
    fun `native TTS missing or throwing degrades cleanly to text-only guidance`() {
        val gw = CountingGateway()
        val events = mutableListOf<VoiceFallbackEvent>()
        val coord = VoiceNavigationCoordinator(
            gateway = gw,
            nativeTtsAvailable = true,
            nativeTtsSpeaker = { _, _ -> throw IllegalStateException("voice pack missing") },
            onFallbackEvent = { events.add(it) }
        )

        val step = coord.handleGuidanceStep("step-tts-fail", "Keep right", VoiceLanguage.TA_IN, isOnline = false)
        assertEquals(VoicePlaybackBackend.TEXT_ONLY_FALLBACK, step.announcement?.backend)
        assertTrue(events.any { it.errorCode == VoiceErrorCode.NATIVE_TTS_ERROR })

        coord.nativeTtsAvailable = false
        val stepNoTts = coord.handleGuidanceStep("step-no-tts", "Exit left", VoiceLanguage.TA_IN, isOnline = false)
        assertEquals(VoicePlaybackBackend.TEXT_ONLY_FALLBACK, stepNoTts.announcement?.backend)
        assertTrue(events.any { it.errorCode == VoiceErrorCode.NATIVE_TTS_UNAVAILABLE })
    }

    @Test
    fun `circuit breaker opens after repeated timeouts and probes again after cooldown`() {
        var nowMs = 1_000L
        val gw = CountingGateway(
            synthesizeBehavior = { throw SocketTimeoutException("proxy timed out") }
        )
        val coord = VoiceNavigationCoordinator(
            gateway = gw,
            nativeTtsAvailable = true,
            clockMs = { nowMs },
            circuitBreakerThreshold = 2,
            circuitBreakerCooldownMs = 30_000L
        )

        // Two consecutive timeouts open the Bulbul circuit
        val a1 = coord.prepareAnnouncement("s1", "Turn left", VoiceLanguage.EN_IN, isOnline = true)
        val a2 = coord.prepareAnnouncement("s2", "Turn right", VoiceLanguage.EN_IN, isOnline = true)
        assertEquals(VoicePlaybackBackend.ANDROID_NATIVE_TTS, a1?.backend)
        assertEquals(VoicePlaybackBackend.ANDROID_NATIVE_TTS, a2?.backend)
        assertEquals(2, gw.synthesizeCalls)
        assertTrue(coord.isSarvamCircuitOpen(VoiceService.BULBUL_TTS))
        assertEquals(VoiceErrorCode.TIMEOUT, coord.lastFallbackEvent?.errorCode)

        // Inside cooldown: zero network calls made
        nowMs += 10_000L
        val a3 = coord.prepareAnnouncement("s3", "Continue", VoiceLanguage.EN_IN, isOnline = true)
        assertEquals(VoicePlaybackBackend.ANDROID_NATIVE_TTS, a3?.backend)
        assertEquals(2, gw.synthesizeCalls)
        assertEquals(VoiceErrorCode.CIRCUIT_OPEN, coord.lastFallbackEvent?.errorCode)

        // After cooldown expires and service recovers: circuit closes automatically
        nowMs += 25_000L
        gw.synthesizeBehavior = { byteArrayOf(9, 8, 7) }
        val a4 = coord.prepareAnnouncement("s4", "Arrived", VoiceLanguage.EN_IN, isOnline = true)
        assertEquals(VoicePlaybackBackend.SARVAM_BULBUL, a4?.backend)
        assertEquals(3, gw.synthesizeCalls)
        assertFalse(coord.isSarvamCircuitOpen(VoiceService.BULBUL_TTS))
    }

    @Test
    fun `mute skips TTS synthesis and native speech and manual reset restores probing`() {
        val gw = CountingGateway(
            transcribeBehavior = { throw UnknownHostException("offline") }
        )
        var nativeSpeaks = 0
        val coord = VoiceNavigationCoordinator(
            gw,
            nativeTtsAvailable = true,
            nativeTtsSpeaker = { _, _ ->
                nativeSpeaks++
                true
            },
            circuitBreakerThreshold = 1
        )
        coord.isMuted = true

        val mutedStep = coord.handleGuidanceStep("m1", "Turn left", VoiceLanguage.HI_IN, isOnline = true)
        assertEquals(0, gw.synthesizeCalls)
        assertEquals(0, nativeSpeaks)
        assertTrue(mutedStep.announcement!!.muted)
        assertEquals(VoicePlaybackBackend.TEXT_ONLY_FALLBACK, mutedStep.announcement!!.backend)
        // On-screen text translation remains available while audio is muted online.
        assertEquals("200 मीटर बाद बाएं मुड़ें", mutedStep.translation.translatedText)

        // Open STT circuit then reset manually
        val r1 = coord.transcribeSafely(byteArrayOf(1), VoiceLanguage.HI_IN, isOnline = true)
        assertTrue(r1 is TranscribeResult.Rejected)
        assertTrue(coord.isSarvamCircuitOpen(VoiceService.SAARAS_STT))
        coord.resetCircuits()
        assertFalse(coord.isSarvamCircuitOpen(VoiceService.SAARAS_STT))

        gw.transcribeBehavior = { "India Gate" }
        val r2 = coord.transcribeSafely(byteArrayOf(1, 2), VoiceLanguage.HI_IN, isOnline = true)
        assertTrue(r2 is TranscribeResult.Success)
        assertEquals("India Gate", (r2 as TranscribeResult.Success).transcript)
    }

    @Test
    fun `http status error classification covers rate limits and server errors`() {
        assertEquals(VoiceErrorCode.RATE_LIMITED, VoiceErrorClassifier.fromHttpStatus(429))
        assertEquals(VoiceErrorCode.CLIENT_ERROR, VoiceErrorClassifier.fromHttpStatus(400))
        assertEquals(VoiceErrorCode.SERVER_ERROR, VoiceErrorClassifier.fromHttpStatus(503))
        assertEquals(VoiceErrorCode.NONE, VoiceErrorClassifier.fromHttpStatus(200))
        assertNotNull(
            VoiceErrorClassifier.messageFor(
                VoiceService.BULBUL_TTS,
                VoiceErrorCode.OFFLINE,
                VoicePlaybackBackend.ANDROID_NATIVE_TTS
            )
        )
    }
}
