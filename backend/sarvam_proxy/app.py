"""Secure FastAPI proxy for Sarvam AI (Saaras STT, Mayura Translate, Bulbul TTS)."""

from __future__ import annotations

import os
import secrets
import time
import io
import base64
import wave
from collections import deque
from threading import Lock
from fastapi.responses import JSONResponse
from fastapi.exceptions import RequestValidationError
from typing import Any

import httpx
from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from pydantic import BaseModel, Field, ConfigDict

from .languages import BULBUL_MODEL, MAYURA_MODEL, SAARAS_MODEL, SUPPORTED_LANGUAGES, WAV_RATE_HZ

SARVAM_BASE_URL = "https://api.sarvam.ai"
SARVAM_TIMEOUT_SEC = float(os.getenv("SARVAM_TIMEOUT_SEC", "15"))
MAX_AUDIO_BYTES = int(os.getenv("MAX_AUDIO_BYTES", str(5 * 1024 * 1024)))
ALLOWED_AUDIO_TYPES = {"audio/wav", "audio/x-wav", "audio/mpeg", "audio/mp3", "audio/ogg", "audio/webm"}

app = FastAPI(title="AeroNavis Sarvam Voice Proxy", version="1.0.0")


_calls: deque[float] = deque()
_lock = Lock()
CALLS_PER_MINUTE = 60


@app.exception_handler(RequestValidationError)
async def invalid_input(request, exc):
    return JSONResponse({"detail": "Invalid voice request"}, status_code=422)


@app.middleware("http")
async def admission(request, call_next):
    if request.method == "POST":
        token = os.getenv("VOICE_GATEWAY_TOKEN", "").strip()
        if len(token) < 32:
            return JSONResponse({"detail": "Gateway unavailable"}, status_code=503)
        supplied = request.headers.get("authorization", "").encode()
        if not secrets.compare_digest(supplied, ("Bearer " + token).encode()):
            return JSONResponse({"detail": "Gateway authentication required"}, status_code=401)
        size = request.headers.get("content-length", "")
        if not size.isascii() or not size.isdigit() or len(size) > 10 or "transfer-encoding" in request.headers:
            return JSONResponse({"detail": "Length required"}, status_code=411)
        limit = MAX_AUDIO_BYTES + 16384 if request.url.path.endswith("/transcribe") else 16384
        if int(size) > limit:
            return JSONResponse({"detail": "Request too large"}, status_code=413)
        with _lock:
            now = time.monotonic()
            while _calls and _calls[0] <= now - 60:
                _calls.popleft()
            if len(_calls) >= CALLS_PER_MINUTE:
                return JSONResponse({"detail": "Voice limit reached"}, status_code=429)
            _calls.append(now)
    return await call_next(request)


def _response(resp: httpx.Response, field: str):
    try:
        if resp.status_code != 200 or len(resp.content) > 3_000_000:
            raise ValueError
        data = resp.json()
        value = data[field]
        if field == "audios":
            if not isinstance(value, list) or len(value) != 1 or not isinstance(value[0], str):
                raise ValueError
            raw = base64.b64decode(value[0], validate=True)
            with wave.open(io.BytesIO(raw)) as clip:
                count = clip.getnframes()
                if (clip.getframerate(), clip.getsampwidth(), clip.getnchannels()) != (WAV_RATE_HZ,2,1):
                    raise ValueError
                frames = clip.readframes(count)
                if not 0 < count <= 30 * WAV_RATE_HZ or len(frames) != 2*count or not any(frames):
                    raise ValueError
        elif not isinstance(value, str) or not value.strip() or len(value) > 4096:
            raise ValueError
        return data
    except (ValueError, KeyError, TypeError, EOFError, wave.Error, OverflowError):
        raise HTTPException(status_code=502, detail="Invalid voice response") from None


def _upstream_client() -> httpx.AsyncClient:
    return httpx.AsyncClient(timeout=SARVAM_TIMEOUT_SEC, trust_env=False, follow_redirects=False)


def _get_api_key() -> str:
    key = os.getenv("SARVAM_API_KEY", "").strip()
    if not key or key == "your_sarvam_api_key_here":
        raise HTTPException(status_code=503, detail="Voice service is not configured")
    return key


class TranslateRequest(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")
    text: str = Field(..., min_length=1, max_length=1000)
    source_language_code: str = "en-IN"
    target_language_code: str


class SynthesizeRequest(BaseModel):
    model_config = ConfigDict(str_strip_whitespace=True, extra="forbid")
    text: str = Field(..., min_length=1, max_length=500)
    target_language_code: str
    speaker: str | None = Field(None, max_length=64, pattern=r"^[a-zA-Z0-9_-]*$")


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
    if file.content_type not in ALLOWED_AUDIO_TYPES:
        raise HTTPException(status_code=415, detail="Unsupported audio format")

    audio_bytes = await file.read(MAX_AUDIO_BYTES + 1)
    if not audio_bytes:
        raise HTTPException(status_code=400, detail="Empty audio payload")
    if len(audio_bytes) > MAX_AUDIO_BYTES:
        raise HTTPException(status_code=413, detail="Audio payload exceeds size limit")

    prefixes = {"audio/wav": (b"RIFF",), "audio/x-wav": (b"RIFF",), "audio/ogg": (b"OggS",),
                "audio/webm": (b"\x1aE\xdf\xa3",), "audio/mpeg": (b"ID3", b"\xff"),
                "audio/mp3": (b"ID3", b"\xff")}
    if not audio_bytes.startswith(prefixes[file.content_type]):
        raise HTTPException(status_code=415, detail="Mismatched audio format")
    lang = SUPPORTED_LANGUAGES[language_code]
    try:
        async with _upstream_client() as client:
            resp = await client.post(
                f"{SARVAM_BASE_URL}/speech-to-text",
                headers={"api-subscription-key": api_key},
                data={"model": SAARAS_MODEL, "language_code": lang.saaras_code},
                files={"file": ("query." + file.content_type.split("/")[-1].removeprefix("x-"), audio_bytes, file.content_type or "audio/wav")},
            )
    except httpx.TimeoutException:
        raise HTTPException(status_code=504, detail="Upstream speech service timed out")
    except httpx.HTTPError:
        raise HTTPException(status_code=502, detail="Upstream speech service unavailable")

    if resp.status_code >= 400:
        raise HTTPException(status_code=502, detail="Upstream speech recognition failed")

    data = _response(resp, "transcript")
    if data.get("language_code") != lang.saaras_code:
        raise HTTPException(status_code=502, detail="Unexpected recognition language")
    return {
        "transcript": data["transcript"],
        "language_code": language_code,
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

    data = _response(resp, "translated_text")
    return {
        "translated_text": data["translated_text"],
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

    data = _response(resp, "audios")
    return {
        "audios": data["audios"],
        "language_code": req.target_language_code,
        "speaker": speaker,
    }
