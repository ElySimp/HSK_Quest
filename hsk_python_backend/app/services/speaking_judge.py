"""
Hybrid Boss speaking evaluator using Google Gemini Interactions API with
deterministic on-server fallback when offline, unconfigured, or rate-limited.
"""
from __future__ import annotations

import asyncio
import json
import re
from typing import Literal

from pydantic import BaseModel, Field

from app.config import get_settings
from app.schemas.battle import SentenceEvalRequest, SentenceEvalResponse

MODEL_CASCADE = (
    "gemini-3.5-flash-lite",
    "gemini-3.1-flash-lite",
    "gemma-4-31b-it",
)

_CJK_CHAR_RE = re.compile(r"[\u4e00-\u9fff]")
_PUNCT_WS_RE = re.compile(r"[\s\W_]+", re.UNICODE)

_CONTEXT_DEICTICS = (
    "这", "那", "它", "这个", "那个", "这些", "那些",
    "这里", "那里", "这儿", "那儿", "我", "我们",
    "你", "你们", "他", "她", "今天", "明天", "昨天", "现在",
)

_CLAUSE_MARKERS = (
    "是", "有", "很", "太", "真", "非常", "不", "没", "在", "会", "能", "可以",
    "想", "要", "喜欢", "爱", "吃", "喝", "去", "来", "回", "买", "卖", "看",
    "听", "说", "读", "写", "学", "做", "给", "让", "把", "被", "比", "觉得",
    "认为", "以为", "因为", "所以", "虽然", "但是", "如果", "了", "着", "过",
    "吗", "吧", "呢", "的", "得", "地", "都", "也", "就", "才", "已经", "正在",
)

_JUDGE_SYSTEM_PROMPT = (
    "You are an encouraging Mandarin Chinese (HSK) examiner grading a student's spoken sentence.\n"
    "Evaluate the recognized speech transcript strictly on these rules:\n"
    "1. exact_match: Uses the required_word accurately in a grammatically valid Mandarin sentence "
    "that fits the topic/prompt and is reasonably complete.\n"
    "2. lenient_match: Uses the required_word and communicates a relevant understandable sentence "
    "with a minor grammar/word-order slip or slightly simple/short phrasing.\n"
    "3. no_match: Missing required_word, completely unrelated to the topic, incoherent/nonsense, "
    "or just isolated words instead of a sentence.\n"
    "Keep `feedback` under 120 characters in English. Provide `corrected_sentence` in Simplified "
    "Chinese only when grade is lenient_match or no_match (otherwise null)."
)


class _GeminiJudgeOutput(BaseModel):
    grade: Literal["exact_match", "lenient_match", "no_match"]
    uses_required_word: bool
    matches_topic: bool
    is_valid_grammar: bool
    feedback: str
    corrected_sentence: str | None = None


def _extract_cjk(text: str) -> str:
    return "".join(_CJK_CHAR_RE.findall(text))


def _evaluate_fallback(req: SentenceEvalRequest) -> SentenceEvalResponse:
    """Deterministic fallback matching the Android offline sentence rubric."""
    clean = req.transcript.strip()
    cjk = _extract_cjk(clean)
    required = req.required_word.strip()

    if len(cjk) < 2:
        return SentenceEvalResponse(
            grade="no_match",
            uses_required_word=False,
            matches_topic=False,
            is_valid_grammar=False,
            feedback="Speak a full Mandarin sentence aloud.",
            corrected_sentence=req.sample_sentence or None,
            evaluator="fallback",
        )

    uses_req = bool(required) and (required in clean)
    distinct_chars = len(set(cjk))
    enough_len = len(cjk) >= max(2, req.min_chars) and distinct_chars >= 3

    matches_topic = any(kw in clean for kw in req.topic_keywords if kw) or any(
        d in clean for d in _CONTEXT_DEICTICS
    )
    has_clause_structure = any(m in clean for m in _CLAUSE_MARKERS) or len(cjk) >= max(5, req.min_chars + 1)

    if not uses_req:
        return SentenceEvalResponse(
            grade="no_match",
            uses_required_word=False,
            matches_topic=matches_topic,
            is_valid_grammar=has_clause_structure,
            feedback=f"Missing required word '{required}' in '{clean}'.",
            corrected_sentence=req.sample_sentence or None,
            evaluator="fallback",
        )

    if not enough_len:
        return SentenceEvalResponse(
            grade="no_match",
            uses_required_word=True,
            matches_topic=matches_topic,
            is_valid_grammar=False,
            feedback=f"Too short or repetitive. Build at least {req.min_chars} characters.",
            corrected_sentence=req.sample_sentence or None,
            evaluator="fallback",
        )

    if matches_topic and has_clause_structure:
        return SentenceEvalResponse(
            grade="exact_match",
            uses_required_word=True,
            matches_topic=True,
            is_valid_grammar=True,
            feedback=f"Great sentence with '{required}'!",
            corrected_sentence=None,
            evaluator="fallback",
        )

    return SentenceEvalResponse(
        grade="lenient_match",
        uses_required_word=True,
        matches_topic=matches_topic,
        is_valid_grammar=has_clause_structure,
        feedback="Understandable! Try linking it more clearly to the scene.",
        corrected_sentence=req.sample_sentence or None,
        evaluator="fallback",
    )


def _parse_json_output(raw_text: str) -> _GeminiJudgeOutput:
    cleaned = raw_text.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```(?:json)?\s*|\s*```$", "", cleaned, flags=re.IGNORECASE | re.DOTALL).strip()
    match = re.search(r"\{.*\}", cleaned, flags=re.DOTALL)
    if match:
        cleaned = match.group(0)
    data = json.loads(cleaned)
    return _GeminiJudgeOutput.model_validate(data)


def _call_gemini_sync(api_key: str, model_name: str, req: SentenceEvalRequest) -> SentenceEvalResponse:
    from google import genai  # type: ignore[import-untyped]

    client = genai.Client(
        api_key=api_key,
        http_options={"timeout": 2500, "retry_options": {"attempts": 1}},
    )
    payload = {
        "hsk_level": req.hsk_level,
        "topic_title": req.topic_title,
        "prompt_instruction": req.prompt_instruction,
        "required_word": req.required_word,
        "min_chars": req.min_chars,
        "sample_sentence": req.sample_sentence,
        "student_transcript": req.transcript.strip(),
    }
    user_input = json.dumps(payload, ensure_ascii=False)

    try:
        interaction = client.interactions.create(
            model=model_name,
            system_instruction=_JUDGE_SYSTEM_PROMPT,
            input=user_input,
            store=False,
            response_format={
                "type": "text",
                "mime_type": "application/json",
                "schema": _GeminiJudgeOutput.model_json_schema(),
            },
        )
        parsed = _parse_json_output(interaction.output_text or "")
    except Exception:
        if not model_name.startswith("gemma"):
            raise
        # Some open-weights Gemma endpoints omit JSON schema enforcement; retry with explicit JSON prompt.
        raw_prompt = (
            f"{_JUDGE_SYSTEM_PROMPT}\n"
            "Return ONLY valid JSON with keys: grade, uses_required_word, matches_topic, "
            "is_valid_grammar, feedback, corrected_sentence.\n"
            f"Input: {user_input}"
        )
        interaction = client.interactions.create(
            model=model_name,
            input=raw_prompt,
            store=False,
        )
        parsed = _parse_json_output(interaction.output_text or "")

    # Deterministic guardrail: never award exact_match/lenient_match if required_word is absent.
    required = req.required_word.strip()
    clean_transcript = _PUNCT_WS_RE.sub("", req.transcript)
    has_required = bool(required) and (required in req.transcript or required in clean_transcript)
    grade = parsed.grade
    uses_required = parsed.uses_required_word and has_required
    feedback = parsed.feedback.strip()[:140]
    corrected = parsed.corrected_sentence

    if not has_required:
        grade = "no_match"
        uses_required = False
        feedback = f"Missing required word '{required}' in '{req.transcript.strip()}'."
        corrected = corrected or req.sample_sentence or None

    return SentenceEvalResponse(
        grade=grade,
        uses_required_word=uses_required,
        matches_topic=parsed.matches_topic,
        is_valid_grammar=parsed.is_valid_grammar,
        feedback=feedback or "Evaluated sentence.",
        corrected_sentence=corrected,
        evaluator=model_name,
    )


async def evaluate_spoken_sentence(req: SentenceEvalRequest) -> SentenceEvalResponse:
    """
    Grades a spoken Mandarin sentence via Gemini Flash Lite cascade,
    falling back seamlessly to deterministic rules when unavailable.
    """
    cjk = _extract_cjk(req.transcript)
    if len(cjk) < 2:
        return _evaluate_fallback(req)

    settings = get_settings()
    api_key = (settings.GEMINI_API_KEY or "").strip()
    if not api_key:
        return _evaluate_fallback(req)

    try:
        from google import genai as _genai  # noqa: F401  # type: ignore[import-untyped]
    except Exception:
        return _evaluate_fallback(req)

    for model_name in MODEL_CASCADE:
        try:
            return await asyncio.wait_for(
                asyncio.to_thread(_call_gemini_sync, api_key, model_name, req),
                timeout=2.8,
            )
        except Exception:
            continue

    return _evaluate_fallback(req)
