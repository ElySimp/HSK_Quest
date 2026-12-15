"""Unit tests for permanent cloud World Map stage progress sync."""
from datetime import datetime, timezone
from pathlib import Path
import sys
import unittest
from unittest.mock import AsyncMock, MagicMock

BACKEND_ROOT = Path(__file__).resolve().parent.parent
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.models.battle import UserStageProgress
from app.models.player import PlayerStats
from app.models.user import User
from app.routers import battle as battle_router
from app.routers import player as player_router
from app.schemas.player import ClearedStageItem


class StageProgressSyncTests(unittest.IsolatedAsyncioTestCase):

    def test_compute_stage_stars_matches_accuracy_thresholds(self):
        self.assertEqual(battle_router._compute_stage_stars(10, 10), 3)
        self.assertEqual(battle_router._compute_stage_stars(10, 9), 3)
        self.assertEqual(battle_router._compute_stage_stars(10, 8), 2)
        self.assertEqual(battle_router._compute_stage_stars(10, 7), 2)
        self.assertEqual(battle_router._compute_stage_stars(10, 6), 1)
        self.assertEqual(battle_router._compute_stage_stars(0, 0), 3)

    async def test_upsert_stage_progress_inserts_and_preserves_best_records(self):
        added: list[UserStageProgress] = []
        mock_result = MagicMock()
        mock_result.scalar_one_or_none.return_value = None

        db = MagicMock()
        db.execute = AsyncMock(return_value=mock_result)
        db.add = MagicMock(side_effect=added.append)
        db.flush = AsyncMock()

        await battle_router._upsert_stage_progress(
            db,
            user_id=7,
            area_id=2,
            monster_type="BOSS",
            stage_index=3,
            stars=2,
            damage_dealt=180,
        )
        self.assertEqual(len(added), 1)
        self.assertEqual(added[0].monster_type, "boss")
        self.assertEqual(added[0].stage_index, 1)
        self.assertEqual(added[0].stars, 2)
        self.assertEqual(added[0].highest_damage, 180)

        # Updating with lower stars/damage never downgrades existing high scores
        existing = added[0]
        mock_result.scalar_one_or_none.return_value = existing
        await battle_router._upsert_stage_progress(
            db,
            user_id=7,
            area_id=2,
            monster_type="boss",
            stage_index=1,
            stars=1,
            damage_dealt=95,
        )
        self.assertEqual(existing.stars, 2)
        self.assertEqual(existing.highest_damage, 180)

        # Higher score upgrades cleanly
        await battle_router._upsert_stage_progress(
            db,
            user_id=7,
            area_id=2,
            monster_type="boss",
            stage_index=1,
            stars=3,
            damage_dealt=240,
        )
        self.assertEqual(existing.stars, 3)
        self.assertEqual(existing.highest_damage, 240)

    def test_build_profile_response_includes_cleared_stages(self):
        user = User(id=4, username="hero", password_hash="x", hsk_target=2, is_test_account=False)
        stats = PlayerStats(
            user_id=4,
            level=5,
            xp=40,
            unspent_stat_points=2,
            stat_str=5,
            stat_dex=3,
            stat_def=2,
            stat_vit=1,
            hp=125,
            max_hp=125,
            survival_hp=125,
            coins=300,
            diamonds=50,
            league="bronze",
            highest_area_cleared=1,
        )
        cleared = [
            ClearedStageItem(area_id=1, monster_type="normal", stage_index=1, stars=3, highest_damage=110),
            ClearedStageItem(area_id=1, monster_type="boss", stage_index=1, stars=3, highest_damage=220),
        ]
        profile = player_router._build_profile_response(user, stats, cleared)
        self.assertEqual(len(profile.cleared_stages), 2)
        self.assertEqual(profile.cleared_stages[1].monster_type, "boss")
        self.assertEqual(profile.cleared_stages[0].highest_damage, 110)
        self.assertIsNotNone(datetime.now(timezone.utc))
