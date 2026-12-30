"""Explicit, synthetic Sarvam REST round trips. Never log payloads or credentials."""

import argparse
import asyncio
import base64
import io
import os
import secrets
import subprocess
import sys
import unicodedata
import wave
from difflib import SequenceMatcher
from pathlib import Path
from unittest.mock import patch

import httpx

from . import app as proxy
from .languages import SUPPORTED_LANGUAGES, WAV_RATE_HZ

ORIGIN = "https://api.sarvam.ai"
FORMATS = {
    "audio/x-wav": ("wav", None),
    "audio/mpeg": ("mp3", "libmp3lame"),
    "audio/mp3": ("mp3", "libmp3lame"),
    "audio/ogg": ("ogg", "libopus"),
    "audio/webm": ("webm", "libopus"),
}


class StopRun(Exception):
    """Stop the matrix on credential, billing or rate-limit errors."""


class ProbeFailure(Exception):
    """Only fixed diagnostics may be printed."""


PROBE_ERRORS = (ProbeFailure, httpx.HTTPError, KeyError, TypeError, ValueError, wave.Error, EOFError)


def check(condition, message):
    if not condition:
        raise ProbeFailure(message)


def decode_wav(audios):
    check(isinstance(audios, list) and len(audios) == 1, "expected one audio clip")
    data = base64.b64decode(audios[0], validate=True)
    with wave.open(io.BytesIO(data)) as wav:
        check((wav.getframerate(), wav.getsampwidth(), wav.getnchannels(), wav.getcomptype())
              == (WAV_RATE_HZ, 2, 1, "NONE"), "unexpected WAV encoding")
        count = wav.getnframes()
        frames = wav.readframes(count)
        check(0 < count <= WAV_RATE_HZ * 30 and len(frames) == count * 2 and any(frames),
              "empty, silent, oversized or incomplete audio")
    return data


def encode(data, fmt, codec):
    if codec is None:
        return data
    return subprocess.run(
        ["ffmpeg", "-nostdin", "-loglevel", "error", "-f", "wav", "-i", "pipe:0",
         "-c:a", codec, "-f", fmt, "pipe:1"],
        input=data, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, check=True,
        env={"PATH": os.environ["PATH"]}, timeout=10,
    ).stdout


def normalize(text):
    return "".join(c for c in unicodedata.normalize("NFC", text).casefold()
                   if unicodedata.category(c)[0] in "LMN")


async def post(client, operation, **kwargs):
    response = await client.post("/api/v1/voice/" + operation, **kwargs)
    check(response.status_code == 200, f"{operation} HTTP {response.status_code}")
    return response.json()


async def transcribe(client, code, audio, text, mime="audio/wav", ext="wav"):
    result = await post(client, "transcribe", data={"language_code": code},
                        files={"file": ("sample." + ext, audio, mime)})
    check(result.get("language_code") == code, "transcription language mismatch")
    transcript = normalize(result["transcript"])
    check(transcript, "empty transcript")
    ratio = SequenceMatcher(None, normalize(text), transcript, autojunk=False).ratio()
    check(ratio >= 0.60, "low round-trip agreement")
    return ratio


async def probe(client, code):
    # A Hindi source exercises Mayura for the English row instead of the identity shortcut.
    source, phrase = ("hi-IN", "अगले चौराहे पर बाएँ मुड़ें।") if code == "en-IN" else (
        "en-IN", "Turn left at the next intersection.")
    translation = await post(client, "translate", json={
        "text": phrase, "source_language_code": source, "target_language_code": code,
    })
    text = translation["translated_text"]
    check(normalize(text) and normalize(text) != normalize(phrase), "translation missing or echoed")
    result = await post(client, "synthesize", json={"text": text, "target_language_code": code})
    check(result["speaker"] == SUPPORTED_LANGUAGES[code].default_speaker, "wrong speaker")
    data = decode_wav(result["audios"])
    score = await transcribe(client, code, data, text)
    return data, text, score


async def run(codes, formats):
    failed = False
    transport = httpx.ASGITransport(app=proxy.app)
    async with httpx.AsyncClient(transport=transport, base_url="http://local", headers={"Authorization": "Bearer " + os.environ["VOICE_GATEWAY_TOKEN"]}) as client:
        for code in codes:
            try:
                audio, text, score = await probe(client, code)
            except StopRun:
                raise
            except PROBE_ERRORS as exc:
                print(code, "FAIL", str(exc) if isinstance(exc, ProbeFailure) else type(exc).__name__)
                failed = True
                continue
            print(code, "PASS", SUPPORTED_LANGUAGES[code].default_speaker, "wav", f"{score:.2f}")
            if formats and code == "en-IN":
                for mime, (ext, codec) in FORMATS.items():
                    try:
                        score = await transcribe(client, code, encode(audio, ext, codec), text, mime, ext)
                        print(mime, "PASS", f"{score:.2f}")
                    except StopRun:
                        raise
                    except (*PROBE_ERRORS, OSError, subprocess.SubprocessError) as exc:
                        print(mime, "FAIL", str(exc) if isinstance(exc, ProbeFailure) else type(exc).__name__)
                        failed = True
    return int(failed)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live", action="store_true", required=True, help="Use billable Sarvam calls")
    parser.add_argument("--language", choices=SUPPORTED_LANGUAGES)
    parser.add_argument("--formats", action="store_true", help="Check five additional English uploads")
    args = parser.parse_args()
    if args.formats and args.language not in (None, "en-IN"):
        parser.error("--formats needs the English row")
    from dotenv import dotenv_values
    key = os.getenv("SARVAM_API_KEY") or dotenv_values(
        Path(__file__).with_name(".env"), interpolate=False
    ).get("SARVAM_API_KEY")
    if not key or not key.strip() or key.strip() == "your_sarvam_api_key_here":
        parser.error("Configure SARVAM_API_KEY privately before running live verification.")

    # Use the in-process proxy and restrict the provider to the public HTTPS origin.
    async def verify_response(response):
        if response.status_code in {401, 402, 403, 429}:
            raise StopRun(response.status_code)
        if response.request.url.path == "/speech-to-text" and response.status_code == 200:
            await response.aread()
            check(response.json().get("language_code"), "provider omitted language code")

    def upstream():
        return httpx.AsyncClient(timeout=15, trust_env=False, follow_redirects=False,
                                 event_hooks={"response": [verify_response]})

    with patch.object(proxy, "SARVAM_BASE_URL", ORIGIN), patch.object(proxy, "_upstream_client", upstream), \
            patch.dict(os.environ, {"SARVAM_API_KEY": key.strip(), "VOICE_GATEWAY_TOKEN": secrets.token_urlsafe(32)}):
        try:
            return asyncio.run(run([args.language] if args.language else SUPPORTED_LANGUAGES, args.formats))
        except StopRun as exc:
            print("Stopped on provider HTTP", exc.args[0])
            return 1


if __name__ == "__main__":
    sys.exit(main())
