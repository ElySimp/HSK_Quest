"""Unit tests for exiting Research & Developer Mode on the backend."""
from pathlib import Path
import sys
import unittest
from unittest.mock import AsyncMock, MagicMock

from fastapi import HTTPException

BACKEND_ROOT = Path(__file__).resolve().parent.parent
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from app.models.user import User
from app.routers import player as player_router


class DevModeExitTests(unittest.IsolatedAsyncioTestCase):

    async def test_exit_dev_mode_revokes_test_account_flag(self):
        user = User(id=11, username="devtester", password_hash="x", hsk_target=3, is_test_account=True)
        mock_result = MagicMock()
        mock_result.scalar_one_or_none.return_value = user

        db = MagicMock()
        db.execute = AsyncMock(return_value=mock_result)
        db.commit = AsyncMock()

        resp = await player_router.exit_dev_mode(user_id=11, db=db)

        self.assertFalse(user.is_test_account)
        self.assertFalse(resp.dev_mode_unlocked)
        self.assertFalse(resp.is_test_account)
        self.assertIn("Passcode required", resp.message)
        db.commit.assert_awaited_once()

    async def test_exit_dev_mode_raises_404_when_user_missing(self):
        mock_result = MagicMock()
        mock_result.scalar_one_or_none.return_value = None

        db = MagicMock()
        db.execute = AsyncMock(return_value=mock_result)
        db.commit = AsyncMock()

        with self.assertRaises(HTTPException) as ctx:
            await player_router.exit_dev_mode(user_id=999, db=db)

        self.assertEqual(ctx.exception.status_code, 404)
        db.commit.assert_not_awaited()
