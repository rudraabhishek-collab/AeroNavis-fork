"""Centralized verified language configuration for Sarvam AI (Saaras + Mayura + Bulbul)."""

from dataclasses import dataclass


@dataclass(frozen=True)
class SupportedLanguage:
    code: str
    name: str
    saaras_code: str
    mayura_code: str
    bulbul_code: str
    default_speaker: str


SUPPORTED_LANGUAGES: dict[str, SupportedLanguage] = {
    "en-IN": SupportedLanguage("en-IN", "English (India)", "en-IN", "en-IN", "en-IN", "shubh"),
    "hi-IN": SupportedLanguage("hi-IN", "Hindi", "hi-IN", "hi-IN", "hi-IN", "shubh"),
    "bn-IN": SupportedLanguage("bn-IN", "Bengali", "bn-IN", "bn-IN", "bn-IN", "shubh"),
    "gu-IN": SupportedLanguage("gu-IN", "Gujarati", "gu-IN", "gu-IN", "gu-IN", "shubh"),
    "kn-IN": SupportedLanguage("kn-IN", "Kannada", "kn-IN", "kn-IN", "kn-IN", "shubh"),
    "ml-IN": SupportedLanguage("ml-IN", "Malayalam", "ml-IN", "ml-IN", "ml-IN", "shubh"),
    "mr-IN": SupportedLanguage("mr-IN", "Marathi", "mr-IN", "mr-IN", "mr-IN", "shubh"),
    "od-IN": SupportedLanguage("od-IN", "Odia", "od-IN", "od-IN", "or-IN", "shubh"),
    "pa-IN": SupportedLanguage("pa-IN", "Punjabi", "pa-IN", "pa-IN", "pa-IN", "shubh"),
    "ta-IN": SupportedLanguage("ta-IN", "Tamil", "ta-IN", "ta-IN", "ta-IN", "shubh"),
    "te-IN": SupportedLanguage("te-IN", "Telugu", "te-IN", "te-IN", "te-IN", "shubh"),
}
