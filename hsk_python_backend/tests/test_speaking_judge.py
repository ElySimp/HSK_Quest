"""Unit tests for the Hybrid Boss speaking sentence evaluator."""
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

BACKEND_ROOT = Path(__file__).resolve().parent.parent
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.config import Settings
from app.schemas.battle import SentenceEvalRequest, SentenceEvalResponse
from app.services import speaking_judge


def _make_request(
    transcript: str,
    required_word: str = "甜",
    min_chars: int = 4,
) -> SentenceEvalRequest:
    return SentenceEvalRequest(
        transcript=transcript,
        hsk_level=1,
        topic_title="Fresh Red Apple",
        prompt_instruction="Describe the apple using '甜'.",
        required_word=required_word,
        topic_keywords=["苹果", "水果", "红", "吃", "喜欢"],
        sample_sentence="这个红苹果很甜。",
        min_chars=min_chars,
    )


class SpeakingJudgeTests(unittest.IsolatedAsyncioTestCase):

    async def test_fallback_exact_match_valid_sentence(self):
        fake_settings = Settings(DATABASE_URL="sqlite+aiosqlite:///:memory:", GEMINI_API_KEY="")
        with patch.object(speaking_judge, "get_settings", return_value=fake_settings):
            res = await speaking_judge.evaluate_spoken_sentence(
                _make_request("这个苹果很甜")
            )
        self.assertEqual(res.grade, "exact_match")
        self.assertTrue(res.uses_required_word)
        self.assertTrue(res.matches_topic)
        self.assertTrue(res.is_valid_grammar)
        self.assertEqual(res.evaluator, "fallback")

    async def test_fallback_rejects_missing_required_word(self):
        fake_settings = Settings(DATABASE_URL="sqlite+aiosqlite:///:memory:", GEMINI_API_KEY="")
        with patch.object(speaking_judge, "get_settings", return_value=fake_settings):
            res = await speaking_judge.evaluate_spoken_sentence(
                _make_request("我喜欢吃大苹果")
            )
        self.assertEqual(res.grade, "no_match")
        self.assertFalse(res.uses_required_word)
        self.assertEqual(res.evaluator, "fallback")

    async def test_fallback_rejects_repetitive_short_spam(self):
        fake_settings = Settings(DATABASE_URL="sqlite+aiosqlite:///:memory:", GEMINI_API_KEY="")
        with patch.object(speaking_judge, "get_settings", return_value=fake_settings):
            res = await speaking_judge.evaluate_spoken_sentence(
                _make_request("甜甜甜甜")
            )
        self.assertEqual(res.grade, "no_match")
        self.assertTrue(res.uses_required_word)
        self.assertFalse(res.is_valid_grammar)

    async def test_cascade_switches_to_backup_model_on_quota_error(self):
        fake_settings = Settings(DATABASE_URL="sqlite+aiosqlite:///:memory:", GEMINI_API_KEY="test-key")
        called_models: list[str] = []

        def fake_gemini_call(api_key: str, model_name: str, req: SentenceEvalRequest) -> SentenceEvalResponse:
            called_models.append(model_name)
            if model_name == "gemini-3.5-flash-lite":
                raise RuntimeError("429 RESOURCE_EXHAUSTED")
            return SentenceEvalResponse(
                grade="exact_match",
                uses_required_word=True,
                matches_topic=True,
                is_valid_grammar=True,
                feedback="Natural sentence using the required word!",
                corrected_sentence=None,
                evaluator=model_name,
            )

        with (
            patch.object(speaking_judge, "get_settings", return_value=fake_settings),
            patch.object(speaking_judge, "_call_gemini_sync", side_effect=fake_gemini_call),
        ):
            res = await speaking_judge.evaluate_spoken_sentence(
                _make_request("我觉得这个红苹果非常甜。")
            )

        self.assertEqual(called_models, ["gemini-3.5-flash-lite", "gemini-3.1-flash-lite"])
        self.assertEqual(res.grade, "exact_match")
        self.assertEqual(res.evaluator, "gemini-3.1-flash-lite")

    async def test_cascade_falls_back_gracefully_when_all_models_fail(self):
        fake_settings = Settings(DATABASE_URL="sqlite+aiosqlite:///:memory:", GEMINI_API_KEY="test-key")

        with (
            patch.object(speaking_judge, "get_settings", return_value=fake_settings),
            patch.object(speaking_judge, "_call_gemini_sync", side_effect=RuntimeError("network down")),
        ):
            res = await speaking_judge.evaluate_spoken_sentence(
                _make_request("这个苹果很甜，我喜欢吃。")
            )

        self.assertEqual(res.grade, "exact_match")
        self.assertEqual(res.evaluator, "fallback")


if __name__ == "__main__":
    unittest.main()
