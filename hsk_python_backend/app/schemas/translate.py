"""
Translator schemas — request and response contracts for AI text and voice translation.
"""
from typing import Literal
from pydantic import BaseModel, Field

SUPPORTED_LANGUAGES: dict[str, str] = {
    "zh": "Mandarin Chinese (Simplified)",
    "id": "Indonesian",
    "en": "English",
    "ja": "Japanese",
    "ko": "Korean",
}


class TextTranslateRequest(BaseModel):
    """Text translation payload between two selected languages."""

    text: str = Field(..., min_length=1, max_length=1500)
    lang_a: str = Field("zh", min_length=2, max_length=5)
    lang_b: str = Field("id", min_length=2, max_length=5)
    direction: Literal["auto", "a_to_b", "b_to_a"] = "auto"


class VoiceTranslateRequest(BaseModel):
    """Base64-encoded spoken audio translation payload between two selected languages."""

    audio_base64: str = Field(..., min_length=32, max_length=3_000_000)
    mime_type: str = Field("audio/wav", min_length=6, max_length=32)
    lang_a: str = Field("zh", min_length=2, max_length=5)
    lang_b: str = Field("id", min_length=2, max_length=5)
    direction: Literal["auto", "a_to_b", "b_to_a"] = "auto"


class TranslateResponse(BaseModel):
    """Normalized translation response with optional tone-marked Pinyin when Mandarin is involved."""

    detected_language: str
    target_language: str
    source_text: str
    source_pinyin: str | None = None
    translated_text: str
    translated_pinyin: str | None = None
    model_used: str
