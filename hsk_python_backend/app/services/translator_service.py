"""
AI Translator service supporting bidirectional text-to-text and multimodal voice-to-text
translation between two user-selected languages using Google Gemini.
"""
from __future__ import annotations

import asyncio
import base64
import binascii
import json
import re
from typing import Literal

from fastapi import HTTPException
from pydantic import BaseModel

from app.config import get_settings
from app.schemas.translate import (
    SUPPORTED_LANGUAGES,
    TextTranslateRequest,
    TranslateResponse,
    VoiceTranslateRequest,
)

TEXT_MODEL_CASCADE = (
    "gemini-3.5-flash-lite",
    "gemini-3.1-flash-lite",
    "gemma-4-31b-it",
)

VOICE_MODEL_CASCADE = (
    "gemini-3.5-flash-lite",
    "gemini-3.1-flash-lite",
)

ALLOWED_AUDIO_MIMES = {
    "audio/wav",
    "audio/m4a",
    "audio/aac",
    "audio/mp3",
    "audio/mpeg",
    "audio/ogg",
    "audio/webm",
}

MAX_AUDIO_BYTES = 2 * 1024 * 1024  # 2 MB cap per clip


class _GeminiTranslateOutput(BaseModel):
    detected_language: str
    target_language: str
    source_text: str
    source_pinyin: str | None = None
    translated_text: str
    translated_pinyin: str | None = None


def _validate_language_pair(lang_a: str, lang_b: str) -> tuple[str, str]:
    a = lang_a.strip().lower()
    b = lang_b.strip().lower()
    if a not in SUPPORTED_LANGUAGES or b not in SUPPORTED_LANGUAGES:
        raise HTTPException(
            status_code=400,
            detail=f"Unsupported language code. Supported: {', '.join(sorted(SUPPORTED_LANGUAGES))}.",
        )
    if a == b:
        raise HTTPException(
            status_code=400,
            detail="Language A and Language B must be different.",
        )
    return a, b


def _build_instruction(
    lang_a: str,
    lang_b: str,
    direction: Literal["auto", "a_to_b", "b_to_a"],
    is_voice: bool,
) -> str:
    name_a = SUPPORTED_LANGUAGES[lang_a]
    name_b = SUPPORTED_LANGUAGES[lang_b]

    if direction == "a_to_b":
        dir_rule = (
            f"The speaker/writer is using {name_a} ('{lang_a}'). "
            f"Set detected_language='{lang_a}', target_language='{lang_b}', and translate into {name_b}."
        )
    elif direction == "b_to_a":
        dir_rule = (
            f"The speaker/writer is using {name_b} ('{lang_b}'). "
            f"Set detected_language='{lang_b}', target_language='{lang_a}', and translate into {name_a}."
        )
    else:
        dir_rule = (
            f"Automatically detect whether the input is {name_a} ('{lang_a}') or {name_b} ('{lang_b}'). "
            f"If it is '{lang_a}', translate to '{lang_b}'. If it is '{lang_b}', translate to '{lang_a}'. "
            f"Only pick '{lang_a}' or '{lang_b}' for detected_language and target_language."
        )

    voice_rule = (
        "Transcribe the spoken audio faithfully into `source_text`. "
        "If the audio contains only silence or unintelligible noise with no spoken words, "
        "return empty strings for `source_text` and `translated_text`. "
        if is_voice
        else "Keep `source_text` equal to the clean user input text. "
    )

    return (
        "You are an accurate, natural bilingual interpreter for a language learning app.\n"
        f"{dir_rule}\n"
        f"{voice_rule}"
        "Whenever `detected_language` is 'zh', populate `source_pinyin` with space-separated tone-marked Pinyin; otherwise null. "
        "Whenever `target_language` is 'zh', use Simplified Chinese (简体中文) for `translated_text` and populate `translated_pinyin` with tone-marked Pinyin; otherwise null. "
        "Make translations natural and conversational rather than stiffly literal."
    )


def _parse_json_output(raw_text: str) -> _GeminiTranslateOutput:
    cleaned = raw_text.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(
            r"^```(?:json)?\s*|\s*```$", "", cleaned, flags=re.IGNORECASE | re.DOTALL
        ).strip()
    match = re.search(r"\{.*\}", cleaned, flags=re.DOTALL)
    if match:
        cleaned = match.group(0)
    return _GeminiTranslateOutput.model_validate(json.loads(cleaned))


def _normalize_output(
    parsed: _GeminiTranslateOutput,
    lang_a: str,
    lang_b: str,
    direction: Literal["auto", "a_to_b", "b_to_a"],
    fallback_source: str | None,
    model_name: str,
) -> TranslateResponse:
    det = parsed.detected_language.strip().lower()
    if direction == "a_to_b":
        det, tgt = lang_a, lang_b
    elif direction == "b_to_a":
        det, tgt = lang_b, lang_a
    else:
        if det not in (lang_a, lang_b):
            det = lang_a
        tgt = lang_b if det == lang_a else lang_a

    src_text = (parsed.source_text or fallback_source or "").strip()
    trans_text = (parsed.translated_text or "").strip()
    src_pinyin = parsed.source_pinyin.strip() if (det == "zh" and parsed.source_pinyin) else None
    tgt_pinyin = parsed.translated_pinyin.strip() if (tgt == "zh" and parsed.translated_pinyin) else None

    return TranslateResponse(
        detected_language=det,
        target_language=tgt,
        source_text=src_text,
        source_pinyin=src_pinyin,
        translated_text=trans_text,
        translated_pinyin=tgt_pinyin,
        model_used=model_name,
    )


def _call_text_sync(
    api_key: str,
    model_name: str,
    req: TextTranslateRequest,
    lang_a: str,
    lang_b: str,
) -> TranslateResponse:
    from google import genai  # type: ignore[import-untyped]

    client = genai.Client(
        api_key=api_key,
        http_options={"timeout": 12000, "retry_options": {"attempts": 1}},
    )
    sys_prompt = _build_instruction(lang_a, lang_b, req.direction, is_voice=False)
    clean_text = req.text.strip()

    try:
        interaction = client.interactions.create(
            model=model_name,
            system_instruction=sys_prompt,
            input=clean_text,
            store=False,
            response_format={
                "type": "text",
                "mime_type": "application/json",
                "schema": _GeminiTranslateOutput.model_json_schema(),
            },
        )
        parsed = _parse_json_output(interaction.output_text or "")
    except Exception:
        if not model_name.startswith("gemma"):
            raise
        raw_prompt = (
            f"{sys_prompt}\n"
            "Return ONLY valid JSON with keys: detected_language, target_language, "
            "source_text, source_pinyin, translated_text, translated_pinyin.\n"
            f"Text: {clean_text}"
        )
        interaction = client.interactions.create(
            model=model_name,
            input=raw_prompt,
            store=False,
        )
        parsed = _parse_json_output(interaction.output_text or "")

    return _normalize_output(parsed, lang_a, lang_b, req.direction, clean_text, model_name)


def _call_voice_sync(
    api_key: str,
    model_name: str,
    clean_b64: str,
    mime_type: str,
    direction: Literal["auto", "a_to_b", "b_to_a"],
    lang_a: str,
    lang_b: str,
) -> TranslateResponse:
    from google import genai  # type: ignore[import-untyped]

    client = genai.Client(
        api_key=api_key,
        http_options={"timeout": 15000, "retry_options": {"attempts": 1}},
    )
    sys_prompt = _build_instruction(lang_a, lang_b, direction, is_voice=True)

    interaction = client.interactions.create(
        model=model_name,
        system_instruction=sys_prompt,
        input=[
            {"type": "text", "text": "Transcribe and translate this spoken audio clip according to the system rules."},
            {"type": "audio", "data": clean_b64, "mime_type": mime_type},
        ],
        store=False,
        response_format={
            "type": "text",
            "mime_type": "application/json",
            "schema": _GeminiTranslateOutput.model_json_schema(),
        },
    )
    parsed = _parse_json_output(interaction.output_text or "")
    return _normalize_output(parsed, lang_a, lang_b, direction, None, model_name)


def _require_gemini_key() -> str:
    api_key = (get_settings().GEMINI_API_KEY or "").strip()
    if not api_key:
        raise HTTPException(
            status_code=503,
            detail="AI Translator is not configured (GEMINI_API_KEY missing).",
        )
    return api_key


async def translate_text(req: TextTranslateRequest) -> TranslateResponse:
    """Translate text between two selected languages using Gemini Flash Lite cascade."""
    clean_text = req.text.strip()
    if not clean_text:
        raise HTTPException(status_code=400, detail="Text cannot be blank.")
    lang_a, lang_b = _validate_language_pair(req.lang_a, req.lang_b)
    api_key = _require_gemini_key()

    for model_name in TEXT_MODEL_CASCADE:
        try:
            res = await asyncio.wait_for(
                asyncio.to_thread(_call_text_sync, api_key, model_name, req, lang_a, lang_b),
                timeout=13.0,
            )
            if res.translated_text:
                return res
        except Exception:
            continue

    raise HTTPException(
        status_code=503,
        detail="AI Translator is temporarily unavailable. Please try again shortly.",
    )


async def translate_voice(req: VoiceTranslateRequest) -> TranslateResponse:
    """Transcribe and translate a spoken audio clip between two selected languages."""
    lang_a, lang_b = _validate_language_pair(req.lang_a, req.lang_b)
    mime = req.mime_type.strip().lower()
    if mime not in ALLOWED_AUDIO_MIMES:
        raise HTTPException(
            status_code=400,
            detail=f"Unsupported audio MIME type '{mime}'.",
        )

    clean_b64 = req.audio_base64.strip()
    try:
        decoded = base64.b64decode(clean_b64, validate=True)
    except (binascii.Error, ValueError) as exc:
        raise HTTPException(status_code=400, detail="Invalid base64 audio payload.") from exc

    if len(decoded) < 256:
        raise HTTPException(status_code=422, detail="Audio clip is too short to recognize.")
    if len(decoded) > MAX_AUDIO_BYTES:
        raise HTTPException(status_code=413, detail="Audio clip exceeds 2 MB limit.")

    api_key = _require_gemini_key()

    last_res: TranslateResponse | None = None
    for model_name in VOICE_MODEL_CASCADE:
        try:
            res = await asyncio.wait_for(
                asyncio.to_thread(
                    _call_voice_sync,
                    api_key,
                    model_name,
                    clean_b64,
                    mime,
                    req.direction,
                    lang_a,
                    lang_b,
                ),
                timeout=16.0,
            )
            last_res = res
            if not res.source_text or not res.translated_text:
                break
            return res
        except Exception:
            continue

    if last_res is not None and (not last_res.source_text or not last_res.translated_text):
        raise HTTPException(
            status_code=422,
            detail="Could not hear clear speech. Please try speaking closer to the mic.",
        )

    raise HTTPException(
        status_code=503,
        detail="AI Voice Translator is temporarily unavailable. Please try again shortly.",
    )
