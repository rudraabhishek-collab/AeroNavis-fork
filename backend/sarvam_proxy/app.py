"""Secure FastAPI proxy for Sarvam AI (Saaras STT, Mayura Translate, Bulbul TTS)."""

from __future__ import annotations

import os
from typing import Any

import httpx
from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from pydantic import BaseModel, Field

from .languages import BULBUL_MODEL, MAYURA_MODEL, SAARAS_MODEL, SUPPORTED_LANGUAGES, WAV_RATE_HZ

SARVAM_BASE_URL = os.getenv("SARVAM_BASE_URL", "https://api.sarvam.ai").rstrip("/")
SARVAM_TIMEOUT_SEC = float(os.getenv("SARVAM_TIMEOUT_SEC", "15"))
MAX_AUDIO_BYTES = int(os.getenv("MAX_AUDIO_BYTES", str(5 * 1024 * 1024)))
ALLOWED_AUDIO_TYPES = {"audio/wav", "audio/x-wav", "audio/mpeg", "audio/mp3", "audio/ogg", "audio/webm"}

app = FastAPI(title="AeroNavis Sarvam Voice Proxy", version="1.0.0")


def _upstream_client() -> httpx.AsyncClient:
    return httpx.AsyncClient(timeout=SARVAM_TIMEOUT_SEC)


def _get_api_key() -> str:
    key = os.getenv("SARVAM_API_KEY", "").strip()
    if not key or key == "your_sarvam_api_key_here":
        raise HTTPException(status_code=503, detail="Voice service is not configured")
    return key


class TranslateRequest(BaseModel):
    text: str = Field(..., min_length=1, max_length=1000)
    source_language_code: str = "en-IN"
    target_language_code: str


class SynthesizeRequest(BaseModel):
    text: str = Field(..., min_length=1, max_length=500)
    target_language_code: str
    speaker: str | None = None


@app.get("/api/v1/voice/languages")
async def list_languages() -> dict[str, Any]:
    return {
        "languages": [
            {"code": lang.code, "name": lang.name, "default_speaker": lang.default_speaker}
            for lang in SUPPORTED_LANGUAGES.values()
        ]
    }


@app.post("/api/v1/voice/transcribe")
async def transcribe_audio(
    file: UploadFile = File(...),
    language_code: str = Form("en-IN"),
) -> dict[str, Any]:
    api_key = _get_api_key()
    if language_code not in SUPPORTED_LANGUAGES:
        raise HTTPException(status_code=400, detail="Unsupported language_code")
    if file.content_type and file.content_type not in ALLOWED_AUDIO_TYPES:
        raise HTTPException(status_code=415, detail="Unsupported audio format")

    audio_bytes = await file.read()
    if not audio_bytes:
        raise HTTPException(status_code=400, detail="Empty audio payload")
    if len(audio_bytes) > MAX_AUDIO_BYTES:
        raise HTTPException(status_code=413, detail="Audio payload exceeds size limit")

    lang = SUPPORTED_LANGUAGES[language_code]
    try:
        async with _upstream_client() as client:
            resp = await client.post(
                f"{SARVAM_BASE_URL}/speech-to-text",
                headers={"api-subscription-key": api_key},
                data={"model": SAARAS_MODEL, "language_code": lang.saaras_code},
                files={"file": (file.filename or "audio.wav", audio_bytes, file.content_type or "audio/wav")},
            )
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="Upstream speech service timed out")
    except httpx.HTTPError:
        raise HTTPException(status_code=502, detail="Upstream speech service unavailable")

    if resp.status_code >= 400:
        raise HTTPException(status_code=502, detail="Upstream speech recognition failed")

    data = resp.json()
    return {
        "transcript": data.get("transcript", ""),
        "language_code": data.get("language_code", language_code),
    }


@app.post("/api/v1/voice/translate")
async def translate_text(req: TranslateRequest) -> dict[str, Any]:
    api_key = _get_api_key()
    if req.target_language_code not in SUPPORTED_LANGUAGES:
        raise HTTPException(status_code=400, detail="Unsupported target_language_code")

    target = SUPPORTED_LANGUAGES[req.target_language_code]
    source = SUPPORTED_LANGUAGES.get(req.source_language_code)
    if source is None and req.source_language_code != "auto":
        raise HTTPException(status_code=400, detail="Unsupported source_language_code")
    if req.source_language_code == req.target_language_code:
        return {"translated_text": req.text, "original_text": req.text}

    try:
        async with _upstream_client() as client:
            resp = await client.post(
                f"{SARVAM_BASE_URL}/translate",
                headers={"api-subscription-key": api_key},
                json={
                    "input": req.text,
                    "source_language_code": source.mayura_code if source else "auto",
                    "target_language_code": target.mayura_code,
                    "model": MAYURA_MODEL,
                },
            )
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="Upstream translation service timed out")
    except httpx.HTTPError:
        raise HTTPException(status_code=502, detail="Upstream translation service unavailable")

    if resp.status_code >= 400:
        raise HTTPException(status_code=502, detail="Upstream translation failed")

    data = resp.json()
    return {
        "translated_text": data.get("translated_text", req.text),
        "original_text": req.text,
    }


@app.post("/api/v1/voice/synthesize")
async def synthesize_speech(req: SynthesizeRequest) -> dict[str, Any]:
    api_key = _get_api_key()
    if req.target_language_code not in SUPPORTED_LANGUAGES:
        raise HTTPException(status_code=400, detail="Unsupported target_language_code")

    target = SUPPORTED_LANGUAGES[req.target_language_code]
    # Older clients explicitly sent the previous model's default.
    speaker = target.default_speaker if req.speaker in (None, "", "shubh") else req.speaker
    try:
        async with _upstream_client() as client:
            resp = await client.post(
                f"{SARVAM_BASE_URL}/text-to-speech",
                headers={"api-subscription-key": api_key},
                json={
                    "text": req.text,
                    "language_code": target.bulbul_code,
                    "speaker": speaker,
                    "model": BULBUL_MODEL,
                    "output_audio_codec": "wav",
                    "speech_sample_rate": WAV_RATE_HZ,
                },
            )
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="Upstream synthesis service timed out")
    except httpx.HTTPError:
        raise HTTPException(status_code=502, detail="Upstream synthesis service unavailable")

    if resp.status_code >= 400:
        raise HTTPException(status_code=502, detail="Upstream speech synthesis failed")

    data = resp.json()
    return {
        "audios": data.get("audios", []),
        "language_code": req.target_language_code,
        "speaker": speaker,
    }
