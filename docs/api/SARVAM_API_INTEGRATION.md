# Sarvam AI Proxy API Integration

This document describes the FastAPI proxy endpoints implemented in [app.py](../../backend/sarvam_proxy/app.py) and consumed by the Android `:core:voice` module.

## Base Configuration

- **Upstream base URL:** `SARVAM_BASE_URL` (default `https://api.sarvam.ai`)
- **Request timeout:** `SARVAM_TIMEOUT_SEC` (default `15` seconds)
- **Max audio upload size:** `MAX_AUDIO_BYTES` (default `5242880` bytes / 5 MiB)

## Endpoints

### 1. List Supported Languages

`GET /api/v1/voice/languages`

Returns the 11 supported languages and default Bulbul speaker (`shubh_enhi_ads`).

**Response (`200 OK`):**
```json
{
  "languages": [
    {
      "code": "en-IN",
      "name": "English (India)",
      "default_speaker": "shubh_enhi_ads"
    }
  ]
}
```

### 2. Speech-to-Text (`saaras:v4`)

`POST /api/v1/voice/transcribe`

Proxies multipart audio uploads to upstream `POST {SARVAM_BASE_URL}/speech-to-text` with `model="saaras:v4"`.

- **Content-Type:** `multipart/form-data`
- **Form fields:**
  - `file`: Audio binary (`audio/wav`, `audio/x-wav`, `audio/mpeg`, `audio/mp3`, `audio/ogg`, `audio/webm`)
  - `language_code`: One of the 11 supported codes (default `en-IN`)

**Response (`200 OK`):**
```json
{
  "transcript": "India Gate",
  "language_code": "en-IN"
}
```

**Error Codes:**
- `400`: Unsupported `language_code` or empty audio payload
- `413`: Audio payload exceeds `MAX_AUDIO_BYTES`
- `415`: Unsupported audio format
- `502`: Upstream speech service unavailable or failed
- `503`: `SARVAM_API_KEY` not configured
- `504`: Upstream speech service timed out

### 3. Text Translation (`mayura:v1`)

`POST /api/v1/voice/translate`

Proxies JSON translation requests to upstream `POST {SARVAM_BASE_URL}/translate` with `model="mayura:v1"`. If `source_language_code == target_language_code`, the proxy returns the input text directly without an upstream call.

**Request Body:**
```json
{
  "text": "Turn left in 200 meters",
  "source_language_code": "en-IN",
  "target_language_code": "hi-IN"
}
```

- `text`: 1 to 1000 characters

**Response (`200 OK`):**
```json
{
  "translated_text": "200 मीटर बाद बाएं मुड़ें",
  "original_text": "Turn left in 200 meters"
}
```

### 4. Text-to-Speech (`bulbul:v4-flash`)

`POST /api/v1/voice/synthesize`

Proxies JSON TTS requests to upstream `POST {SARVAM_BASE_URL}/text-to-speech` with `model="bulbul:v4-flash"`. The proxy maps the client’s `target_language_code` to upstream `language_code` and requests 16 kHz WAV. Legacy `shubh` selects the v4 default. See the [compatibility checks](SARVAM_COMPATIBILITY.md).

**Request Body:**
```json
{
  "text": "200 मीटर बाद बाएं मुड़ें",
  "target_language_code": "hi-IN",
  "speaker": "shubh_enhi_ads"
}
```

- `text`: 1 to 500 characters
- `speaker`: Optional; defaults to the language's `default_speaker` (`shubh_enhi_ads`)

**Response (`200 OK`):**
```json
{
  "audios": ["<base64-audio>"],
  "language_code": "hi-IN",
  "speaker": "shubh_enhi_ads"
}
```
