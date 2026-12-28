"""Canonical language and voice settings for the AeroNavis REST proxy."""

from dataclasses import dataclass

SAARAS_MODEL = "saaras:v4"
MAYURA_MODEL = "mayura:v1"
BULBUL_MODEL = "bulbul:v4-flash"
BULBUL_SPEAKER = "shubh_enhi_ads"
WAV_RATE_HZ = 16000


@dataclass(frozen=True)
class SupportedLanguage:
    code: str
    name: str
    saaras_code: str
    mayura_code: str
    bulbul_code: str
    default_speaker: str = BULBUL_SPEAKER


# All three REST endpoints use od-IN. Realtime speech recognition uses or-IN.
SUPPORTED_LANGUAGES = {
    code: SupportedLanguage(code, name, code, code, code)
    for code, name in (
        ("en-IN", "English (India)"),
        ("hi-IN", "Hindi"),
        ("bn-IN", "Bengali"),
        ("gu-IN", "Gujarati"),
        ("kn-IN", "Kannada"),
        ("ml-IN", "Malayalam"),
        ("mr-IN", "Marathi"),
        ("od-IN", "Odia"),
        ("pa-IN", "Punjabi"),
        ("ta-IN", "Tamil"),
        ("te-IN", "Telugu"),
    )
}
