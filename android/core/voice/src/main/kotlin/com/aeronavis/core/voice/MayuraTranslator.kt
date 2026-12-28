package com.aeronavis.core.voice

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import java.util.concurrent.TimeUnit

/** The AeroNavis proxy owns the Sarvam credential and selects mayura:v1. */
class MayuraTranslator internal constructor(origin: String, client: OkHttpClient) : InstructionTranslator {
    constructor(origin: String) : this(origin, OkHttpClient())

    private val endpoint = origin.toHttpUrl().apply {
        require(isHttps && username.isEmpty() && password.isEmpty() && encodedPath == "/" &&
            query == null && fragment == null)
    }.newBuilder().addPathSegments("api/v1/voice/translate").build()

    private val http = client.newBuilder()
        .callTimeout(2, TimeUnit.SECONDS)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    override fun translate(text: String, targetLanguage: VoiceLanguage): String? {
        val payload = JsonObject().apply {
            addProperty("text", text)
            addProperty("source_language_code", VoiceLanguage.EN_IN.code)
            addProperty("target_language_code", targetLanguage.code)
        }
        val request = Request.Builder().url(endpoint)
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Cache-Control", "no-store")
            .build()
        http.newCall(request).execute().use { response ->
            if (response.code != 200) return null
            val body = response.body ?: return null
            if (body.source().request(16_385L)) return null
            val json = JsonParser.parseString(body.string()).asJsonObject
            fun string(key: String) = json[key]?.takeIf {
                it.isJsonPrimitive && it.asJsonPrimitive.isString
            }?.asString
            if (string("original_text") != text) return null
            val translated = string("translated_text") ?: return null
            return translated.takeIf { it.isNotBlank() && it != text }
        }
    }
}
