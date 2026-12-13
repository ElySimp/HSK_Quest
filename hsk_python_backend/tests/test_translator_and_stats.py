"""Unit tests for AI Translator service cascade and atomic batch stat allocation."""
import base64
from pathlib import Path
import sys
import unittest
from unittest.mock import AsyncMock, MagicMock, patch

from fastapi import HTTPException

BACKEND_ROOT = Path(__file__).resolve().parent.parent
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.config import Settings
from app.models.player import PlayerStats
from app.routers import player as player_router
from app.schemas.player import AllocateStatsBatchRequest
from app.schemas.translate import TextTranslateRequest, TranslateResponse, VoiceTranslateRequest
from app.services import translator_service


class TranslatorServiceTests(unittest.IsolatedAsyncioTestCase):

    async def test_translate_text_auto_detect_and_cascade(self):
        fake_settings = Settings(DATABASE_URL="sqlite+aiosqlite:///:memory:", GEMINI_API_KEY="test-key")
        called_models: list[str] = []

        def fake_text_call(
            api_key: str,
            model_name: str,
            req: TextTranslateRequest,
            lang_a: str,
            lang_b: str,
        ) -> TranslateResponse:
            called_models.append(model_name)
            if model_name == "gemini-3.5-flash-lite":
                raise RuntimeError("429 quota")
            return TranslateResponse(
                detected_language="zh",
                target_language="id",
                source_text="你好，请问洗手间在哪里？",
                source_pinyin="Nǐ hǎo, qǐngwèn xǐshǒujiān zài nǎlǐ?",
                translated_text="Halo, permisi, toiletnya di sebelah mana?",
                translated_pinyin=None,
                model_used=model_name,
            )

        with (
            patch.object(translator_service, "get_settings", return_value=fake_settings),
            patch.object(translator_service, "_call_text_sync", side_effect=fake_text_call),
        ):
            res = await translator_service.translate_text(
                TextTranslateRequest(
                    text="你好，请问洗手间在哪里？",
                    lang_a="zh",
                    lang_b="id",
                    direction="auto",
                )
            )

        self.assertEqual(called_models, ["gemini-3.5-flash-lite", "gemini-3.1-flash-lite"])
        self.assertEqual(res.detected_language, "zh")
        self.assertEqual(res.target_language, "id")
        self.assertEqual(res.translated_text, "Halo, permisi, toiletnya di sebelah mana?")
        self.assertEqual(res.source_pinyin, "Nǐ hǎo, qǐngwèn xǐshǒujiān zài nǎlǐ?")

    async def test_translate_voice_returns_mandarin_target_and_pinyin(self):
        fake_settings = Settings(DATABASE_URL="sqlite+aiosqlite:///:memory:", GEMINI_API_KEY="test-key")
        sample_wav = base64.b64encode(b"RIFF" + b"\x00" * 400).decode("ascii")

        def fake_voice_call(
            api_key: str,
            model_name: str,
            clean_b64: str,
            mime_type: str,
            direction: str,
            lang_a: str,
            lang_b: str,
        ) -> TranslateResponse:
            self.assertEqual(mime_type, "audio/wav")
            return TranslateResponse(
                detected_language="id",
                target_language="zh",
                source_text="Saya mau beli dua cangkir teh panas.",
                source_pinyin=None,
                translated_text="我想买两杯热茶。",
                translated_pinyin="Wǒ xiǎng mǎi liǎng bēi rè chá.",
                model_used=model_name,
            )

        with (
            patch.object(translator_service, "get_settings", return_value=fake_settings),
            patch.object(translator_service, "_call_voice_sync", side_effect=fake_voice_call),
        ):
            res = await translator_service.translate_voice(
                VoiceTranslateRequest(
                    audio_base64=sample_wav,
                    mime_type="audio/wav",
                    lang_a="zh",
                    lang_b="id",
                    direction="auto",
                )
            )

        self.assertEqual(res.detected_language, "id")
        self.assertEqual(res.target_language, "zh")
        self.assertEqual(res.translated_text, "我想买两杯热茶。")
        self.assertEqual(res.translated_pinyin, "Wǒ xiǎng mǎi liǎng bēi rè chá.")

    async def test_translate_voice_rejects_short_or_bad_mime(self):
        tiny_wav = base64.b64encode(b"1234567890" * 3).decode("ascii")
        with self.assertRaises(HTTPException) as ctx_mime:
            await translator_service.translate_voice(
                VoiceTranslateRequest(audio_base64=tiny_wav, mime_type="audio/bad")
            )
        self.assertEqual(ctx_mime.exception.status_code, 400)

        with self.assertRaises(HTTPException) as ctx_short:
            await translator_service.translate_voice(
                VoiceTranslateRequest(audio_base64=tiny_wav, mime_type="audio/wav")
            )
        self.assertEqual(ctx_short.exception.status_code, 422)


class BatchStatAllocationTests(unittest.IsolatedAsyncioTestCase):

    async def test_allocate_stats_batch_updates_all_stats_and_vit_hp(self):
        stats = PlayerStats(
            user_id=1,
            level=3,
            xp=25,
            unspent_stat_points=6,
            stat_str=2,
            stat_dex=1,
            stat_def=0,
            stat_vit=1,
            hp=100,
            max_hp=115,
            survival_hp=100,
            coins=500,
            diamonds=20,
            league="bronze",
            highest_area_cleared=1,
        )
        fake_db = MagicMock()
        fake_db.flush = AsyncMock()

        with patch.object(player_router, "_load_and_sync_stats", AsyncMock(return_value=stats)):
            res = await player_router.allocate_stats_batch(
                AllocateStatsBatchRequest(stat_str=2, stat_dex=1, stat_def=1, stat_vit=2),
                user_id=1,
                db=fake_db,
            )

        self.assertEqual(res.stat_str, 4)
        self.assertEqual(res.stat_dex, 2)
        self.assertEqual(res.stat_def, 1)
        self.assertEqual(res.stat_vit, 3)
        self.assertEqual(res.unspent_stat_points, 0)
        self.assertEqual(res.max_hp, 125)  # base 100 + 3*5 VIT + (3-1)*5 level
        self.assertEqual(res.hp, 110)

    async def test_allocate_stats_batch_rejects_excess_or_empty(self):
        stats = PlayerStats(
            user_id=1,
            level=2,
            xp=0,
            unspent_stat_points=3,
            stat_str=0,
            stat_dex=0,
            stat_def=0,
            stat_vit=0,
            hp=105,
            max_hp=105,
            survival_hp=105,
            coins=0,
            diamonds=0,
            league="bronze",
            highest_area_cleared=0,
        )
        fake_db = MagicMock()
        fake_db.flush = AsyncMock()

        with patch.object(player_router, "_load_and_sync_stats", AsyncMock(return_value=stats)):
            with self.assertRaises(HTTPException) as ctx_empty:
                await player_router.allocate_stats_batch(
                    AllocateStatsBatchRequest(),
                    user_id=1,
                    db=fake_db,
                )
            self.assertEqual(ctx_empty.exception.status_code, 400)

            with self.assertRaises(HTTPException) as ctx_excess:
                await player_router.allocate_stats_batch(
                    AllocateStatsBatchRequest(stat_str=4),
                    user_id=1,
                    db=fake_db,
                )
            self.assertEqual(ctx_excess.exception.status_code, 400)


if __name__ == "__main__":
    unittest.main()
