"""Unit tests for admin key enforcement, unlock_all_stages, delete_player, and admin_grant payload helpers."""
import argparse
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

from fastapi import HTTPException
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession, async_sessionmaker, create_async_engine

BACKEND_ROOT = Path(__file__).resolve().parent.parent
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

import admin_grant
from app.config import Settings
from app.database import Base
from app.models.battle import UserStageProgress
from app.models.pet import Pet
from app.models.player import PlayerStats
from app.models.user import User
from app.routers import admin as admin_router
from app.routers import player as player_router


def _make_args(**overrides) -> argparse.Namespace:
    defaults = {
        "cheat": False,
        "diamonds": None,
        "coins": None,
        "hp": None,
        "max_hp": None,
        "level": None,
        "xp": None,
        "stat_points": None,
        "stat_str": None,
        "stat_dex": None,
        "stat_def": None,
        "stat_vit": None,
        "area": None,
        "league": None,
        "test_account": None,
        "unlock_stages": False,
        "set": False,
    }
    defaults.update(overrides)
    return argparse.Namespace(**defaults)


class AdminGrantPayloadTests(unittest.TestCase):

    def test_cheat_preset_and_explicit_override(self):
        payload = admin_grant.build_update_payload(_make_args(cheat=True, level=75, diamonds=50000))
        self.assertEqual(payload["level"], 75)
        self.assertEqual(payload["diamonds"], 50000)
        self.assertEqual(payload["coins"], 999999)
        self.assertEqual(payload["highest_area_cleared"], 9)
        self.assertEqual(payload["league"], "radiant")
        self.assertTrue(payload["is_test_account"])
        self.assertTrue(payload["unlock_all_stages"])

    def test_set_zero_diamonds_and_coins_is_respected(self):
        payload = admin_grant.build_update_payload(
            _make_args(diamonds=0, coins=0, set=True),
            current={"diamonds": 500, "coins": 300, "max_hp": 100},
        )
        self.assertEqual(payload["diamonds"], 0)
        self.assertEqual(payload["coins"], 0)

    def test_additive_mode_adds_to_current_balance(self):
        payload = admin_grant.build_update_payload(
            _make_args(diamonds=250, coins=100, set=False),
            current={"diamonds": 1000, "coins": 400, "max_hp": 120},
        )
        self.assertEqual(payload["diamonds"], 1250)
        self.assertEqual(payload["coins"], 500)


class AdminAuthDependencyTests(unittest.TestCase):

    def test_verify_admin_key_rejects_missing_or_wrong_key(self):
        fake_settings = Settings(DATABASE_URL="sqlite+aiosqlite:///:memory:", ADMIN_API_KEY="top-secret-key")
        with patch.object(admin_router, "get_settings", return_value=fake_settings):
            with self.assertRaises(HTTPException) as ctx_missing:
                admin_router.verify_admin_key(None)
            self.assertEqual(ctx_missing.exception.status_code, 401)

            with self.assertRaises(HTTPException) as ctx_wrong:
                admin_router.verify_admin_key("wrong-key")
            self.assertEqual(ctx_wrong.exception.status_code, 401)

            self.assertEqual(admin_router.verify_admin_key("top-secret-key"), "top-secret-key")

    def test_sensitive_admin_routes_require_verify_admin_key(self):
        route_deps: dict[tuple[str, str], set] = {}
        for router in (player_router.router, admin_router.router):
            for route in router.routes:
                methods = getattr(route, "methods", set()) or set()
                deps = {d.dependency for d in getattr(route, "dependencies", [])}
                for method in methods:
                    route_deps[(method, route.path)] = deps

        self.assertIn(admin_router.verify_admin_key, route_deps[("POST", "/api/player/admin/grant")])
        self.assertIn(admin_router.verify_admin_key, route_deps[("GET", "/api/player/admin/vocab-analytics")])
        self.assertIn(admin_router.verify_admin_key, route_deps[("DELETE", "/api/admin/players/{user_id}")])


class AdminEndpointsDbTests(unittest.IsolatedAsyncioTestCase):

    async def asyncSetUp(self):
        self.engine = create_async_engine("sqlite+aiosqlite:///:memory:", echo=False)
        async with self.engine.begin() as conn:
            await conn.run_sync(Base.metadata.create_all)
        self.session_maker = async_sessionmaker(self.engine, class_=AsyncSession, expire_on_commit=False)

    async def asyncTearDown(self):
        await self.engine.dispose()

    async def test_unlock_all_stages_is_idempotent_and_delete_cleans_children(self):
        async with self.session_maker() as db:
            user = User(username="DemoCheat", password_hash="hashed", hsk_target=1)
            db.add(user)
            await db.flush()
            user_id = user.id
            db.add(PlayerStats(user_id=user_id, level=1, hp=100, max_hp=100, survival_hp=100))
            db.add(Pet(user_id=user_id, name="Wood Rat", pet_type="wood_rat", rarity="common"))
            await db.commit()

            # First unlock_all_stages call creates 9 * 9 = 81 rows.
            req = admin_router.AdminUpdateStatsRequest(
                level=50,
                highest_area_cleared=9,
                league="radiant",
                is_test_account=True,
                unlock_all_stages=True,
            )
            updated = await admin_router.update_player_stats(user_id=user_id, body=req, db=db)
            self.assertEqual(updated.level, 50)
            self.assertEqual(updated.highest_area_cleared, 9)
            self.assertTrue(updated.is_test_account)

            rows_first = (
                await db.execute(select(UserStageProgress).where(UserStageProgress.user_id == user_id))
            ).scalars().all()
            self.assertEqual(len(rows_first), 81)

            # Repeating unlock_all_stages must not create duplicates.
            await admin_router.update_player_stats(user_id=user_id, body=req, db=db)
            rows_second = (
                await db.execute(select(UserStageProgress).where(UserStageProgress.user_id == user_id))
            ).scalars().all()
            self.assertEqual(len(rows_second), 81)

            # Delete removes user and all associated records cleanly.
            res = await admin_router.delete_player(user_id=user_id, db=db)
            self.assertTrue(res["success"])
            self.assertEqual(res["deleted_user_id"], user_id)

            self.assertIsNone((await db.execute(select(User).where(User.id == user_id))).scalar_one_or_none())
            self.assertEqual(
                (await db.execute(select(PlayerStats).where(PlayerStats.user_id == user_id))).scalars().all(),
                [],
            )
            self.assertEqual(
                (await db.execute(select(Pet).where(Pet.user_id == user_id))).scalars().all(),
                [],
            )
            self.assertEqual(
                (await db.execute(select(UserStageProgress).where(UserStageProgress.user_id == user_id))).scalars().all(),
                [],
            )

            # Deleting a second time raises 404.
            with self.assertRaises(HTTPException) as ctx_404:
                await admin_router.delete_player(user_id=user_id, db=db)
            self.assertEqual(ctx_404.exception.status_code, 404)


if __name__ == "__main__":
    unittest.main()
