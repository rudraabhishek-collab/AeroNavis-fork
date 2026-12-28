# Offline-First Fallback & Voice Error Handling (#142)

`:core:voice` treats Sarvam AI (`saaras:v4`, `mayura:v1`, `bulbul:v4-flash`) as strictly optional. Offline maps, local destination search (`:core:maps:search`), routing (`:core:maps:router`), and sensor fusion keep running at 100% in airplane mode or during proxy outages.

## Fallback Ladder

| Stage | Online & Healthy | Offline / Error / Circuit Open | Next Fallback |
| --- | --- | --- | --- |
| **STT (`Saaras`)** | `POST /api/v1/voice/transcribe` | `OFFLINE_OR_UNREACHABLE` (`0` network calls when offline) | Manual typing into `:core:maps:search` |
| **Translation (`Mayura`)** | Cached or `POST /api/v1/voice/translate` | Local cache hit if present; else original instruction (`usedFallback = true`) | Native TTS / text-only with original text |
| **TTS (`Bulbul`)** | `POST /api/v1/voice/synthesize` | `ANDROID_NATIVE_TTS` via `NativeTtsSpeaker` | `TEXT_ONLY_FALLBACK` (if native TTS unavailable or fails) |
| **Muted** | `TEXT_ONLY_FALLBACK` (`muted = true`, `0` network calls) | `TEXT_ONLY_FALLBACK` (`muted = true`, `0` network calls) | On-screen maneuver text |

## Circuit Breaker & Error Classification

- Per-service `VoiceCircuitBreaker` (`failureThreshold = 2`, `cooldownMs = 30_000L` by default) prevents repeated timeouts from stalling turn guidance during outages or tunnel dropouts.
- After cooldown expires, a half-open probe automatically runs when `isOnline == true`; `resetCircuits()` clears cooldowns immediately when connectivity returns.
- `VoiceErrorClassifier` maps `SocketTimeoutException` / `InterruptedIOException` → `TIMEOUT`, `UnknownHostException` / `ConnectException` / `IOException` → `OFFLINE`, HTTP `429` → `RATE_LIMITED`, `4xx` → `CLIENT_ERROR`, `5xx` → `SERVER_ERROR`.
- `VoiceFallbackEvent` records redacted service, error code, selected backend, circuit state, failure count, and a user-facing fallback message — never raw audio, transcripts, coordinates, or API keys.

## Key APIs

- [VoiceFallbackModels.kt](src/main/kotlin/com/aeronavis/core/voice/VoiceFallbackModels.kt) — `VoiceService`, `VoiceErrorCode`, `VoiceFallbackEvent`, `NativeTtsSpeaker`, `VoiceGuidanceStepResult`, `VoiceCircuitBreaker`, `VoiceErrorClassifier`.
- [VoiceNavigationCoordinator.kt](src/main/kotlin/com/aeronavis/core/voice/VoiceNavigationCoordinator.kt) — backward-compatible coordinator with `handleGuidanceStep()`, `transcribeSafely()`, `isSarvamCircuitOpen()`, `resetCircuits()`, `recentFallbackEvents()`.
- [VoiceOfflineFallbackTest.kt](src/test/kotlin/com/aeronavis/core/voice/VoiceOfflineFallbackTest.kt) — verifies zero network calls in airplane mode, local cache reuse, native TTS failure fallback, circuit-breaker cooldown/recovery, mute, and HTTP status classification.
