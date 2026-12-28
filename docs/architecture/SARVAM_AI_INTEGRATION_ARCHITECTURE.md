# Sarvam AI Integration Architecture

## Overview

AeroNavis integrates **Sarvam AI** as an optional, online-only multilingual voice assistance layer on top of its offline-first navigation core. Core positioning, map rendering, local destination search (`:core:maps:search`), and routing (`:core:maps:router`) operate with zero network dependency; Sarvam AI is invoked strictly through the backend proxy (`backend/sarvam_proxy/`) when connectivity is available and falls back immediately to Android native TTS or text-only guidance when offline or unreachable.

## System Topology

```text
+-----------------------------------+       HTTPS (no API key on device)       +-----------------------------------+
| Android Client                    | ---------------------------------------> | backend/sarvam_proxy (FastAPI)    |
|  - :feature:voice-search (UI)     |                                          |  - GET  /api/v1/voice/languages   |
|  - :core:voice (STT/Mayura/TTS)   | <--------------------------------------- |  - POST /api/v1/voice/transcribe  |
+-----------------------------------+                                          |  - POST /api/v1/voice/translate   |
         |                                                                     |  - POST /api/v1/voice/synthesize  |
         v (offline fallback)                                                  +-----------------------------------+
  Android Native TTS / Text-Only Guidance                                                        |
  + Local Destination Search (:core:maps:search)                                                 v (api-subscription-key)
                                                                               +-----------------------------------+
                                                                               | Sarvam AI Upstream                |
                                                                               |  - saaras:v4 (STT)                |
                                                                               |  - mayura:v1 (Translation)        |
                                                                               |  - bulbul:v4-flash (TTS)          |
                                                                               +-----------------------------------+
```

## Module Responsibilities

| Component | Location | Responsibility |
| --- | --- | --- |
| Voice Proxy Service | [app.py](../../backend/sarvam_proxy/app.py) | Validates inputs, enforces size/format limits, injects `SARVAM_API_KEY`, and proxies requests to Sarvam AI. |
| Language Registry | [languages.py](../../backend/sarvam_proxy/languages.py) | Centralized 11-language mapping (`code`, `saaras_code`, `mayura_code`, `bulbul_code`, `default_speaker`). |
| Core Voice Coordination | [VoiceNavigationCoordinator.kt](../../android/core/voice/src/main/kotlin/com/aeronavis/core/voice/VoiceNavigationCoordinator.kt) | Coordinates Saaras STT confirmation, Mayura translation caching, and Bulbul TTS with offline fallback. |
| Saaras STT Client & Search Bridge | [SaarasTranscribeClient.kt](../../android/core/voice/src/main/kotlin/com/aeronavis/core/voice/SaarasTranscribeClient.kt), [VoiceDestinationSearchBridge.kt](../../android/core/voice/src/main/kotlin/com/aeronavis/core/voice/VoiceDestinationSearchBridge.kt) | Calls `POST /api/v1/voice/transcribe`, rejects empty/unclear transcripts, and submits confirmed queries to `:core:maps:search`. |
| Voice Search & Language UI | [VoiceSearchScreens.kt](../../android/feature/voice-search/src/main/kotlin/org/aeronavis/voicesearch/VoiceSearchScreens.kt) | Compose mic button, recording state, editable transcript, graceful mic permission handling, and 11-language local persistence. |

## Supported Languages (11 Indian Languages)

All three Sarvam models share the 11-language set defined in [languages.py](../../backend/sarvam_proxy/languages.py):

- `en-IN` (English (India))
- `hi-IN` (Hindi)
- `bn-IN` (Bengali)
- `gu-IN` (Gujarati)
- `kn-IN` (Kannada)
- `ml-IN` (Malayalam)
- `mr-IN` (Marathi)
- `od-IN` (Odia — maps to `or-IN` for Bulbul TTS)
- `pa-IN` (Punjabi)
- `ta-IN` (Tamil)
- `te-IN` (Telugu)

## Offline-First & Failure Isolation

1. **No blocking on network:** If the proxy is unreachable, times out (`SARVAM_TIMEOUT_SEC`, default `15`s), or returns an HTTP error, navigation continues without interruption.
2. **STT failure:** `SaarasTranscribeClient` returns `RejectionReason.OFFLINE_OR_UNREACHABLE` or `HTTP_ERROR`, and `VoiceSearchScreen` lets the driver type the destination manually into `:core:maps:search`.
3. **Translation/TTS failure:** `VoiceNavigationCoordinator` falls back to `ANDROID_NATIVE_TTS` or `TEXT_ONLY_FALLBACK`.
