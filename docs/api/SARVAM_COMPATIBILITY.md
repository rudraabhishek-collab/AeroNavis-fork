# Sarvam REST compatibility matrix · #145

**Live verification pending.** Local checks use an in-process FastAPI proxy, an intercepted upstream transport and synthetic audio. A local pass confirms request mapping and validation only. The [central configuration](../../backend/sarvam_proxy/languages.py) supplies the proxy catalog and model identifiers. Tests compare both Android language enums against that catalog.

| Language | Saaras v4 REST | Mayura v1 | Bulbul v4 Flash | Local | Live |
|---|---|---|---|---|---|
| English (India) | en-IN | en-IN | en-IN | Pass | Pending |
| Hindi | hi-IN | hi-IN | hi-IN | Pass | Pending |
| Bengali | bn-IN | bn-IN | bn-IN | Pass | Pending |
| Gujarati | gu-IN | gu-IN | gu-IN | Pass | Pending |
| Kannada | kn-IN | kn-IN | kn-IN | Pass | Pending |
| Malayalam | ml-IN | ml-IN | ml-IN | Pass | Pending |
| Marathi | mr-IN | mr-IN | mr-IN | Pass | Pending |
| Odia | od-IN | od-IN | od-IN | Pass | Pending |
| Punjabi | pa-IN | pa-IN | pa-IN | Pass | Pending |
| Tamil | ta-IN | ta-IN | ta-IN | Pass | Pending |
| Telugu | te-IN | te-IN | te-IN | Pass | Pending |

Sarvam documents `od-IN` for these three REST endpoints and `or-IN` for realtime speech recognition. See the [language reference](https://docs.sarvam.ai/api/getting-started/supported-languages) and [translation API](https://docs.sarvam.ai/api-reference/text/translate-text).

The [Bulbul model guide](https://docs.sarvam.ai/api/api-guides-tutorials/text-to-speech/how-to/choose-a-model) identifies `shubh_enhi_ads` as the v4 Flash default. The proxy maps the previous `shubh` default to that persona. Other explicit speakers are forwarded for provider validation. The public proxy keeps `target_language_code` and sends `language_code` to the [upstream REST endpoint](https://docs.sarvam.ai/api-reference/text-to-speech/convert).

## Reproduce

Use Python 3.12 and FFmpeg with libmp3lame and libopus. From the repository root, in a disposable virtual environment, run

```sh
python -m pip install -r backend/sarvam_proxy/requirements.txt
python -m unittest backend.sarvam_proxy.test_matrix backend.sarvam_proxy.test_sarvam_proxy
```

For the live gate, supply a test-only SARVAM_API_KEY through the environment or the ignored backend/sarvam_proxy/.env file. See [key management](../security/SARVAM_API_KEY_MANAGEMENT.md). These commands make billable requests using synthetic directions only. The first runs one language. The second runs all eleven including Odia and the additional English upload probes.

```sh
python -m backend.sarvam_proxy.verify_matrix --live --language od-IN
python -m backend.sarvam_proxy.verify_matrix --live --formats
```

The full run makes up to 38 upstream requests. Ten rows translate from English. English translates from Hindi to avoid the proxy's same-language shortcut. Each result is synthesized, checked for one nonempty nonsilent 16 kHz mono PCM16 WAV of at most 30 seconds, then transcribed by Saaras. The runner requires a matching language code and a normalized character similarity of at least 0.60. This threshold is a smoke test, not a translation quality rating. Review direction and pronunciation separately before field use.

The primary upload uses audio/wav for all rows. English also exercises audio/x-wav, audio/mpeg, audio/mp3, audio/ogg and audio/webm. Local tests check real container signatures and multipart forwarding. Live acceptance requires the provider response for each MIME type. A missing FFmpeg encoder, skipped test, missing key, timeout or failed row leaves that check unverified. Save only language codes, speaker IDs, format names, status and scores. Never attach payloads, headers, keys or audio.
