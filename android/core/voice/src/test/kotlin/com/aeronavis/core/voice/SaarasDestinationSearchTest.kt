package com.aeronavis.core.voice

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class FakeMultipartTransport(
    private val responder: (url: String, fields: Map<String, String>, fileBytes: ByteArray) -> MultipartHttpResponse
) : MultipartHttpTransport {
    var lastUrl: String? = null
    var lastFields: Map<String, String> = emptyMap()

    override fun postMultipart(
        url: String,
        fields: Map<String, String>,
        fileFieldName: String,
        fileName: String,
        contentType: String,
        fileBytes: ByteArray,
        timeoutMs: Int
    ): MultipartHttpResponse {
        lastUrl = url
        lastFields = fields
        return responder(url, fields, fileBytes)
    }
}

class SaarasDestinationSearchTest {

    @Test
    fun `valid transcribe response returns ready for confirmation and submits to search`() {
        val transport = FakeMultipartTransport { _, _, _ ->
            MultipartHttpResponse(200, """{"transcript":"  India   Gate ","language_code":"hi-IN"}""")
        }
        val client = SaarasTranscribeClient("https://voice.example.com/", transport)
        val coordinator = VoiceNavigationCoordinator(gateway = null)
        val submittedQueries = mutableListOf<String>()
        val bridge = VoiceDestinationSearchBridge(client, coordinator) { query ->
            submittedQueries.add(query)
            42L
        }

        val transcribed = bridge.transcribeForConfirmation(byteArrayOf(1, 2, 3), VoiceLanguage.HI_IN)
        assertTrue(transcribed is VoiceSearchOutcome.ReadyForConfirmation)
        transcribed as VoiceSearchOutcome.ReadyForConfirmation
        assertEquals("India Gate", transcribed.transcript)
        assertEquals("hi-IN", transcribed.languageCode)
        assertEquals("https://voice.example.com/api/v1/voice/transcribe", transport.lastUrl)
        assertEquals("hi-IN", transport.lastFields["language_code"])
        assertTrue(submittedQueries.isEmpty())

        val submitted = bridge.confirmAndSearch(transcribed.transcript)
        assertTrue(submitted is VoiceSearchOutcome.SearchSubmitted)
        submitted as VoiceSearchOutcome.SearchSubmitted
        assertEquals("India Gate", submitted.confirmedQuery)
        assertEquals(42L, submitted.revision)
        assertEquals(listOf("India Gate"), submittedQueries)
    }

    @Test
    fun `empty audio and empty or unclear transcripts are rejected without querying search`() {
        val clientEmpty = SaarasTranscribeClient("https://voice.example.com", FakeMultipartTransport { _, _, _ ->
            MultipartHttpResponse(200, """{"transcript":"ignored"}""")
        })
        val coordinator = VoiceNavigationCoordinator(gateway = null)
        val submittedQueries = mutableListOf<String>()
        val bridgeEmpty = VoiceDestinationSearchBridge(clientEmpty, coordinator) { q ->
            submittedQueries.add(q)
            1L
        }

        val emptyAudioOutcome = bridgeEmpty.transcribeForConfirmation(byteArrayOf(), VoiceLanguage.EN_IN)
        assertTrue(emptyAudioOutcome is VoiceSearchOutcome.Rejected)
        assertEquals(RejectionReason.EMPTY_AUDIO, (emptyAudioOutcome as VoiceSearchOutcome.Rejected).reason)

        for (unclear in listOf("", "   ", "...", "?", "[unclear]", "a")) {
            val unclearClient = SaarasTranscribeClient("https://voice.example.com", FakeMultipartTransport { _, _, _ ->
                MultipartHttpResponse(200, """{"transcript":"$unclear","language_code":"en-IN"}""")
            })
            val bridgeUnclear = VoiceDestinationSearchBridge(unclearClient, coordinator) { q ->
                submittedQueries.add(q)
                1L
            }
            val outcome = bridgeUnclear.transcribeForConfirmation(byteArrayOf(9, 8), VoiceLanguage.EN_IN)
            assertTrue("Expected rejection for '$unclear'", outcome is VoiceSearchOutcome.Rejected)
            assertEquals(
                RejectionReason.EMPTY_OR_UNCLEAR_TRANSCRIPT,
                (outcome as VoiceSearchOutcome.Rejected).reason
            )
            val confirmOutcome = bridgeUnclear.confirmAndSearch(unclear)
            assertTrue(confirmOutcome is VoiceSearchOutcome.Rejected)
        }

        assertTrue(submittedQueries.isEmpty())
    }

    @Test
    fun `unreachable or error responses return explicit rejections`() {
        val offlineClient = SaarasTranscribeClient("https://voice.example.com", FakeMultipartTransport { _, _, _ ->
            throw IOException("Network unreachable")
        })
        val coordinator = VoiceNavigationCoordinator(gateway = null)
        val offlineBridge = VoiceDestinationSearchBridge(offlineClient, coordinator) { 1L }

        val offlineOutcome = offlineBridge.transcribeForConfirmation(byteArrayOf(1, 2), VoiceLanguage.TA_IN)
        assertTrue(offlineOutcome is VoiceSearchOutcome.Rejected)
        assertEquals(RejectionReason.OFFLINE_OR_UNREACHABLE, (offlineOutcome as VoiceSearchOutcome.Rejected).reason)

        val httpErrorClient = SaarasTranscribeClient("https://voice.example.com", FakeMultipartTransport { _, _, _ ->
            MultipartHttpResponse(503, """{"detail":"Voice service is not configured"}""")
        })
        val errorBridge = VoiceDestinationSearchBridge(httpErrorClient, coordinator) { 1L }
        val errorOutcome = errorBridge.transcribeForConfirmation(byteArrayOf(1, 2), VoiceLanguage.TA_IN)
        assertTrue(errorOutcome is VoiceSearchOutcome.Rejected)
        assertEquals(RejectionReason.HTTP_ERROR, (errorOutcome as VoiceSearchOutcome.Rejected).reason)
    }

    @org.junit.Test fun validatesPcmAndTransport() {
        val samples = byteArrayOf(1,2,3,4)
        val wav = PcmClip.encode(samples)
        org.junit.Assert.assertArrayEquals(samples,PcmClip.decode(wav))
        wav[24] = 0
        org.junit.Assert.assertNull(PcmClip.decode(wav))
        org.junit.Assert.assertTrue(runCatching { SaarasTranscribeClient("http://example.org") }.isFailure)
        org.junit.Assert.assertTrue(runCatching { BulbulClient("https://user@example.org") }.isFailure)
    }

    @Test fun transportSendsBoundedMultipartAndRejectsOversizedTranscript() {
        var calls = 0
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            calls++
            assertEquals("https://proxy.example/api/v1/voice/transcribe", request.url.toString())
            assertEquals("no-store", request.header("Cache-Control"))
            val buffer = Buffer()
            val body = requireNotNull(request.body)
            body.writeTo(buffer)
            assertEquals(buffer.size, body.contentLength())
            val multipart = buffer.readUtf8()
            assertTrue(multipart.contains("name=\"language_code\""))
            assertTrue(multipart.contains("name=\"file\""))
            assertTrue(multipart.contains("od-IN"))
            val transcript = if (calls == 1) "Market" else "x".repeat(65536)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                .body("""{"transcript":"$transcript","language_code":"od-IN"}""".toResponseBody()).build()
        }.build()
        val client = SaarasTranscribeClient("https://proxy.example", VoiceMultipartTransport(http))
        assertTrue(client.transcribe(byteArrayOf(1, 2), VoiceLanguage.OD_IN) is TranscribeResult.Success)
        assertTrue(client.transcribe(byteArrayOf(1, 2), VoiceLanguage.OD_IN) is TranscribeResult.Rejected)
        assertEquals(2, calls)
    }
}
