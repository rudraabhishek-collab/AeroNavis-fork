# Sarvam AI API Key Management

## Admission boundary

Keep VOICE_GATEWAY_TOKEN separate from SARVAM_API_KEY. Supply both using backend secret management. Never place either in BuildConfig, launch arguments, logs or a tracked environment file. Authenticate users at the trusted gateway, restrict proxy ingress to it and rotate gateway credentials independently. See [access controls and limitations](../api/SARVAM_API_INTEGRATION.md).


## Security Principles

1. **Never embed API keys in the Android app:** The Android APK (`:core:voice`, `:feature:voice-search`) must never ship `SARVAM_API_KEY` in `BuildConfig`, resources, or source code. All authenticated requests to Sarvam AI go through `backend/sarvam_proxy/`.
2. **Never commit real keys:** Real API keys, tokens, or `.env` files containing live credentials must never be committed to Git. Only placeholder templates belong in version control.

## Environment Configuration

The proxy reads its configuration from environment variables documented in [backend/sarvam_proxy/.env.example](../../backend/sarvam_proxy/.env.example):

```env
SARVAM_API_KEY=your_sarvam_api_key_here
VOICE_GATEWAY_TOKEN=
SARVAM_TIMEOUT_SEC=15
MAX_AUDIO_BYTES=5242880
```

- `SARVAM_API_KEY`: Required server-side secret passed to Sarvam AI in the `api-subscription-key` HTTP header.
- If `SARVAM_API_KEY` is missing, blank, or still set to `your_sarvam_api_key_here`, `_get_api_key()` in [app.py](../../backend/sarvam_proxy/app.py) fails closed with HTTP `503` (`"Voice service is not configured"`).

## Local Development Setup

1. Copy the template locally (do not commit the resulting `.env` file):
   ```sh
   cp backend/sarvam_proxy/.env.example backend/sarvam_proxy/.env
   ```
2. Set `SARVAM_API_KEY` in your local `.env` or shell environment before starting the FastAPI server.
3. Run unit tests offline using mocked upstream responses ([test_sarvam_proxy.py](../../backend/sarvam_proxy/test_sarvam_proxy.py)) without needing a live key.

## Production & Rotation Guidelines

- Store `SARVAM_API_KEY` in your deployment platform's secret manager (never in container images, CI logs, or repository files).
- Rotate the key immediately if accidental exposure is suspected, and update the secret store before revoking the previous key.
- Do not log `api-subscription-key` headers, raw audio payloads, or user destination transcripts in proxy access or error logs.
