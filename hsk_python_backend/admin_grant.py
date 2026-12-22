"""
Admin CLI tool for MaoCAT — works remotely against the GCP VM HTTPS API (--mode api, default)
using only Python's standard library, or directly against PostgreSQL (--mode db) inside Docker.

Usage examples (from local laptop):
  python hsk_python_backend/admin_grant.py --list
  python hsk_python_backend/admin_grant.py --db-stats
  python hsk_python_backend/admin_grant.py DemoHero --create-password secret123 --cheat
  python hsk_python_backend/admin_grant.py Flax --cheat
  python hsk_python_backend/admin_grant.py Flax --diamonds 50000 --coins 10000
  python hsk_python_backend/admin_grant.py Flax --diamonds 0 --set
  python hsk_python_backend/admin_grant.py Flax --heal
  python hsk_python_backend/admin_grant.py OldUser --delete
  python hsk_python_backend/admin_grant.py OldUser --delete --yes
"""
from __future__ import annotations

import argparse
import asyncio
import getpass
import json
import os
from pathlib import Path
import sys
import urllib.error
import urllib.request
from typing import Any

DEFAULT_API_URL = "https://catquest.duckdns.org"
ENV_FILE_PATH = Path(__file__).resolve().parent / ".env"

CHEAT_PRESET: dict[str, Any] = {
    "level": 50,
    "max_hp": 500,
    "hp": 500,
    "survival_hp": 500,
    "stat_str": 60,
    "stat_dex": 60,
    "stat_def": 60,
    "stat_vit": 60,
    "unspent_stat_points": 100,
    "diamonds": 999999,
    "coins": 999999,
    "highest_area_cleared": 9,
    "league": "radiant",
    "is_test_account": True,
    "unlock_all_stages": True,
}


def load_dotenv_values(env_path: Path = ENV_FILE_PATH) -> dict[str, str]:
    """Parse key=value pairs from .env without requiring python-dotenv."""
    values: dict[str, str] = {}
    if not env_path.is_file():
        return values
    for raw_line in env_path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, val = line.split("=", 1)
        cleaned_key = key.strip()
        cleaned_val = val.strip().strip('"').strip("'")
        if cleaned_key:
            values[cleaned_key] = cleaned_val
    return values


def resolve_config(flag_url: str | None, flag_key: str | None, need_key: bool = True) -> tuple[str, str]:
    """Resolve base URL and ADMIN_API_KEY from CLI flags, environment, .env, or prompt."""
    dotenv = load_dotenv_values()
    base_url = (
        flag_url
        or os.environ.get("ADMIN_BASE_URL")
        or dotenv.get("ADMIN_BASE_URL")
        or DEFAULT_API_URL
    ).rstrip("/")

    api_key = (
        flag_key
        or os.environ.get("ADMIN_API_KEY")
        or dotenv.get("ADMIN_API_KEY")
        or ""
    ).strip()

    if need_key and not api_key:
        if sys.stdin.isatty():
            api_key = getpass.getpass("Enter ADMIN_API_KEY: ").strip()
        if not api_key:
            raise SystemExit(
                "Error: ADMIN_API_KEY not found. Pass --key <KEY>, set ADMIN_API_KEY env var, "
                "or add it to hsk_python_backend/.env."
            )
    return base_url, api_key


def api_request(
    base_url: str,
    method: str,
    path: str,
    api_key: str | None = None,
    payload: dict[str, Any] | None = None,
    timeout: int = 20,
) -> Any:
    """Send an HTTP/HTTPS JSON request using stdlib urllib."""
    url = f"{base_url.rstrip('/')}{path}"
    headers: dict[str, str] = {
        "Accept": "application/json",
        "User-Agent": "MaoCAT-AdminCLI/1.0",
    }
    if api_key:
        headers["X-Admin-Key"] = api_key

    data: bytes | None = None
    if payload is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(payload).encode("utf-8")

    req = urllib.request.Request(url, data=data, headers=headers, method=method.upper())
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as exc:
        body = exc.read().decode("utf-8", errors="ignore")
        detail = body
        try:
            parsed = json.loads(body)
            if isinstance(parsed, dict) and "detail" in parsed:
                detail = str(parsed["detail"])
        except json.JSONDecodeError:
            pass

        if exc.code == 401:
            raise RuntimeError(
                f"HTTP 401 Unauthorized on {method} {path}: {detail}. "
                "Check that your ADMIN_API_KEY matches the server .env."
            ) from exc
        if exc.code in (404, 405) and method.upper() == "DELETE" and "/api/admin/players/" in path:
            raise RuntimeError(
                f"HTTP {exc.code} on {method} {path}: {detail}. "
                "If the GCP VM has not been updated yet, run `git pull && docker compose up -d --build backend` on the VM."
            ) from exc
        raise RuntimeError(f"HTTP {exc.code} on {method} {path}: {detail}") from exc
    except urllib.error.URLError as exc:
        raise RuntimeError(f"Network error contacting {url}: {exc.reason}") from exc


def build_update_payload(args: argparse.Namespace, current: dict[str, Any] | None = None) -> dict[str, Any]:
    """
    Build a partial AdminUpdateStatsRequest payload.
    Pure helper so unit tests can verify cheat presets, additive updates, and --set 0 behavior.
    """
    payload: dict[str, Any] = {}
    if args.cheat:
        payload.update(CHEAT_PRESET)

    if args.diamonds is not None:
        if args.set or args.cheat:
            payload["diamonds"] = max(0, args.diamonds)
        else:
            base = int(current.get("diamonds", 0)) if current else 0
            payload["diamonds"] = max(0, base + args.diamonds)

    if args.coins is not None:
        if args.set or args.cheat:
            payload["coins"] = max(0, args.coins)
        else:
            base = int(current.get("coins", 0)) if current else 0
            payload["coins"] = max(0, base + args.coins)

    if args.max_hp is not None:
        payload["max_hp"] = max(1, args.max_hp)

    if args.hp is not None:
        clamped_hp = max(0, args.hp)
        payload["hp"] = clamped_hp
        payload["survival_hp"] = clamped_hp
        current_max_hp = int(payload.get("max_hp", current.get("max_hp", 100) if current else 100))
        if clamped_hp > current_max_hp:
            payload["max_hp"] = clamped_hp

    if args.level is not None:
        payload["level"] = max(1, args.level)

    if args.xp is not None:
        payload["xp"] = max(0, args.xp)

    if args.stat_points is not None:
        payload["unspent_stat_points"] = max(0, args.stat_points)

    if args.stat_str is not None:
        payload["stat_str"] = max(0, args.stat_str)

    if args.stat_dex is not None:
        payload["stat_dex"] = max(0, args.stat_dex)

    if args.stat_def is not None:
        payload["stat_def"] = max(0, args.stat_def)

    if args.stat_vit is not None:
        payload["stat_vit"] = max(0, args.stat_vit)

    if args.area is not None:
        payload["highest_area_cleared"] = max(0, min(9, args.area))

    if args.league is not None:
        payload["league"] = args.league.strip().lower()

    if args.test_account is not None:
        payload["is_test_account"] = args.test_account == "true"

    if args.unlock_stages:
        payload["unlock_all_stages"] = True

    return payload


def format_players_table(players: list[dict[str, Any]]) -> str:
    """Format player rows as a readable ASCII table."""
    if not players:
        return "No players registered."
    header = (
        f"{'ID':>4}  {'USERNAME':<18} {'LVL':>3} {'HSK':>3} {'AREA':>4} "
        f"{'HP':>9} {'COINS':>8} {'GEMS':>8} {'LEAGUE':<10} {'TEST':<4}"
    )
    sep = "-" * len(header)
    lines = [header, sep]
    for p in players:
        hp_str = f"{p.get('hp', 0)}/{p.get('max_hp', 0)}"
        test_flag = "yes" if p.get("is_test_account") else "no"
        lines.append(
            f"{p.get('user_id', 0):>4}  {str(p.get('username', '')):<18} "
            f"{p.get('level', 1):>3} {p.get('hsk_target', 1):>3} {p.get('highest_area_cleared', 0):>4} "
            f"{hp_str:>9} {p.get('coins', 0):>8} {p.get('diamonds', 0):>8} "
            f"{str(p.get('league', 'bronze')):<10} {test_flag:<4}"
        )
    return "\n".join(lines)


def print_player_summary(player: dict[str, Any], header: str = "ADMIN SUCCESS") -> None:
    """Print a concise summary of a player's current stats."""
    print("\n" + "=" * 56)
    print(f"[{header}] '{player.get('username')}' (ID: {player.get('user_id')})")
    print("=" * 56)
    print(f"Level / XP  : {player.get('level')} / {player.get('xp')} XP")
    print(f"HP / Max HP : {player.get('hp')}/{player.get('max_hp')} (survival: {player.get('survival_hp')})")
    print(f"Coins       : {player.get('coins')}")
    print(f"Diamonds    : {player.get('diamonds')}")
    print(
        f"Stats       : STR={player.get('stat_str')} DEX={player.get('stat_dex')} "
        f"DEF={player.get('stat_def')} VIT={player.get('stat_vit')} "
        f"(unspent={player.get('unspent_stat_points')})"
    )
    print(f"Area / Tier : {player.get('highest_area_cleared')}/9 · {player.get('league')}")
    print(f"Test Acct   : {player.get('is_test_account')}")
    print("=" * 56 + "\n")


def confirm_deletion(username: str, user_id: int, skip_confirm: bool) -> bool:
    """Prompt for typed username confirmation unless --yes is passed."""
    if skip_confirm:
        return True
    if not sys.stdin.isatty():
        print("Refusing to delete in non-interactive mode without --yes.")
        return False
    reply = input(
        f"WARNING: Permanently delete '{username}' (ID {user_id}) and ALL progress/pets/history? "
        f"Type '{username}' to confirm: "
    ).strip()
    return reply == username


def find_player_by_username(players: list[dict[str, Any]], username: str) -> dict[str, Any] | None:
    target = username.strip().lower()
    for p in players:
        if str(p.get("username", "")).strip().lower() == target:
            return p
    return None


def run_api_mode(args: argparse.Namespace) -> None:
    base_url, api_key = resolve_config(args.url, args.key, need_key=True)

    if args.list:
        players = api_request(base_url, "GET", "/api/admin/players", api_key=api_key)
        print(format_players_table(players))
        return

    if args.db_stats:
        stats = api_request(base_url, "GET", "/api/admin/maintenance/stats", api_key=api_key)
        print(json.dumps(stats, indent=2))
        return

    if not args.username:
        raise SystemExit("Error: provide a username, or use --list / --db-stats.")

    players = api_request(base_url, "GET", "/api/admin/players", api_key=api_key)
    player = find_player_by_username(players, args.username)

    if args.delete:
        if not player:
            raise SystemExit(f"User '{args.username}' not found on {base_url}.")
        uid = int(player["user_id"])
        uname = str(player["username"])
        if not confirm_deletion(uname, uid, args.yes):
            print("Cancelled.")
            return
        res = api_request(base_url, "DELETE", f"/api/admin/players/{uid}", api_key=api_key)
        print(res.get("message", f"Deleted user '{uname}' (ID {uid})."))
        return

    if not player and args.create_password:
        reg_payload = {
            "username": args.username.strip(),
            "password": args.create_password,
            "hsk_target": max(1, min(9, args.hsk_target)),
        }
        reg_res = api_request(base_url, "POST", "/api/auth/register", payload=reg_payload)
        created_user = reg_res.get("user", {})
        print(f"Registered new user '{created_user.get('username')}' (ID {created_user.get('id')}).")
        players = api_request(base_url, "GET", "/api/admin/players", api_key=api_key)
        player = find_player_by_username(players, args.username)

    if not player:
        raise SystemExit(
            f"User '{args.username}' not found on {base_url}. "
            "Pass --create-password <pw> to register it first."
        )

    uid = int(player["user_id"])
    payload = build_update_payload(args, current=player)

    if args.heal:
        heal_res = api_request(base_url, "POST", f"/api/admin/players/{uid}/quick-heal", api_key=api_key)
        print(heal_res.get("message", f"Healed '{player['username']}'."))
        if not payload:
            return

    if not payload and not args.heal:
        if args.diamonds is None and args.coins is None:
            payload = {"diamonds": int(player.get("diamonds", 0)) + 10000}

    updated = api_request(
        base_url,
        "PUT",
        f"/api/admin/players/{uid}/stats",
        api_key=api_key,
        payload=payload,
    )
    print_player_summary(updated)


async def run_db_mode(args: argparse.Namespace) -> None:
    """Direct PostgreSQL mode (run inside Docker backend container or against local DB)."""
    from sqlalchemy import delete, select

    from app.database import async_session, engine
    from app.models import (
        BattleHistory,
        DailyClaim,
        DailyQuestRecord,
        Inventory,
        Leaderboard,
        Pet,
        PlayerStats,
        User,
        UserStageProgress,
        UserVocabMastery,
        WeaknessLog,
    )
    from app.models.battle import QuestionAttemptLog
    from app.utils.security import hash_password

    async with async_session() as db:
        if args.list:
            stmt = (
                select(User, PlayerStats)
                .outerjoin(PlayerStats, PlayerStats.user_id == User.id)
                .order_by(User.id.asc())
            )
            rows = (await db.execute(stmt)).all()
            items = [
                {
                    "user_id": u.id,
                    "username": u.username,
                    "hsk_target": u.hsk_target,
                    "is_test_account": bool(u.is_test_account),
                    "level": s.level if s else 1,
                    "hp": s.hp if s else 100,
                    "max_hp": s.max_hp if s else 100,
                    "coins": s.coins if s else 0,
                    "diamonds": s.diamonds if s else 0,
                    "league": s.league if s else "bronze",
                    "highest_area_cleared": s.highest_area_cleared if s else 0,
                }
                for u, s in rows
            ]
            print(format_players_table(items))
            await engine.dispose()
            return

        if args.db_stats:
            from app.services.maintenance_service import get_database_table_stats

            print(json.dumps(await get_database_table_stats(db), indent=2))
            await engine.dispose()
            return

        if not args.username:
            await engine.dispose()
            raise SystemExit("Error: provide a username, or use --list / --db-stats.")

        user = (
            await db.execute(select(User).where(User.username.ilike(args.username.strip())))
        ).scalar_one_or_none()

        if args.delete:
            if not user:
                await engine.dispose()
                raise SystemExit(f"User '{args.username}' not found in database.")
            if not confirm_deletion(user.username, user.id, args.yes):
                print("Cancelled.")
                await engine.dispose()
                return
            uid = user.id
            uname = user.username
            for model in (
                QuestionAttemptLog,
                BattleHistory,
                WeaknessLog,
                UserVocabMastery,
                UserStageProgress,
                DailyQuestRecord,
                DailyClaim,
                Leaderboard,
                Inventory,
                Pet,
                PlayerStats,
            ):
                await db.execute(delete(model).where(model.user_id == uid))
            await db.delete(user)
            await db.commit()
            print(f"User '{uname}' (ID {uid}) and all associated records deleted.")
            await engine.dispose()
            return

        if not user and args.create_password:
            user = User(
                username=args.username.strip(),
                password_hash=hash_password(args.create_password),
                hsk_target=max(1, min(9, args.hsk_target)),
            )
            db.add(user)
            await db.flush()
            db.add(PlayerStats(user_id=user.id))
            await db.flush()
            print(f"Created new user '{user.username}' (ID {user.id}).")

        if not user:
            await engine.dispose()
            raise SystemExit(
                f"User '{args.username}' not found in database. "
                "Pass --create-password <pw> to create it first."
            )

        stats = (
            await db.execute(select(PlayerStats).where(PlayerStats.user_id == user.id))
        ).scalar_one_or_none()
        if not stats:
            stats = PlayerStats(user_id=user.id)
            db.add(stats)
            await db.flush()

        current = {
            "diamonds": stats.diamonds,
            "coins": stats.coins,
            "max_hp": stats.max_hp,
        }
        payload = build_update_payload(args, current=current)
        if args.heal:
            stats.hp = stats.max_hp
            stats.survival_hp = stats.max_hp
        if not payload and not args.heal:
            payload = {"diamonds": stats.diamonds + 10000}

        if "is_test_account" in payload:
            user.is_test_account = bool(payload["is_test_account"])
        for field in (
            "coins",
            "diamonds",
            "max_hp",
            "hp",
            "survival_hp",
            "level",
            "xp",
            "unspent_stat_points",
            "stat_str",
            "stat_dex",
            "stat_def",
            "stat_vit",
            "league",
            "highest_area_cleared",
        ):
            if field in payload:
                setattr(stats, field, payload[field])

        if payload.get("unlock_all_stages"):
            max_area = max(1, min(9, stats.highest_area_cleared or 9))
            existing_rows = (
                await db.execute(
                    select(
                        UserStageProgress.area_id,
                        UserStageProgress.monster_type,
                        UserStageProgress.stage_index,
                    ).where(UserStageProgress.user_id == user.id)
                )
            ).all()
            existing_keys = {(r[0], r[1], r[2]) for r in existing_rows}
            for area_id in range(1, max_area + 1):
                for idx in range(1, 5):
                    for mtype in ("normal", "elite"):
                        key = (area_id, mtype, idx)
                        if key not in existing_keys:
                            db.add(
                                UserStageProgress(
                                    user_id=user.id,
                                    area_id=area_id,
                                    monster_type=mtype,
                                    stage_index=idx,
                                    stars=3,
                                )
                            )
                boss_key = (area_id, "boss", 1)
                if boss_key not in existing_keys:
                    db.add(
                        UserStageProgress(
                            user_id=user.id,
                            area_id=area_id,
                            monster_type="boss",
                            stage_index=1,
                            stars=3,
                        )
                    )

        await db.commit()
        await db.refresh(stats)
        print_player_summary(
            {
                "user_id": user.id,
                "username": user.username,
                "level": stats.level,
                "xp": stats.xp,
                "hp": stats.hp,
                "max_hp": stats.max_hp,
                "survival_hp": stats.survival_hp,
                "coins": stats.coins,
                "diamonds": stats.diamonds,
                "stat_str": stats.stat_str,
                "stat_dex": stats.stat_dex,
                "stat_def": stats.stat_def,
                "stat_vit": stats.stat_vit,
                "unspent_stat_points": stats.unspent_stat_points,
                "highest_area_cleared": stats.highest_area_cleared,
                "league": stats.league,
                "is_test_account": bool(user.is_test_account),
            }
        )

    await engine.dispose()


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="MaoCAT Admin CLI (remote HTTPS API by default, or direct DB inside Docker)."
    )
    parser.add_argument("username", nargs="?", help="Target username (omit with --list / --db-stats)")
    parser.add_argument("--mode", choices=("api", "db"), default="api", help="Execution mode (default: api)")
    parser.add_argument("--url", default=None, help=f"Backend base URL (default: {DEFAULT_API_URL})")
    parser.add_argument("--key", default=None, help="ADMIN_API_KEY (or set env / hsk_python_backend/.env)")

    action_group = parser.add_argument_group("Admin actions")
    action_group.add_argument("--list", action="store_true", help="List all registered players")
    action_group.add_argument("--db-stats", action="store_true", help="Show database row count telemetry")
    action_group.add_argument("--heal", action="store_true", help="Restore player HP and survival HP to max_hp")
    action_group.add_argument("--delete", action="store_true", help="Permanently delete target user and all data")
    action_group.add_argument("--yes", action="store_true", help="Skip interactive confirmation prompt for --delete")
    action_group.add_argument(
        "--create-password",
        default=None,
        help="Register the user with this password if it does not exist yet",
    )
    action_group.add_argument("--hsk-target", type=int, default=1, help="HSK target (1-9) when creating a user")

    stat_group = parser.add_argument_group("Stats & cheat options")
    stat_group.add_argument(
        "--cheat",
        action="store_true",
        help="Apply full demo/cheat preset (Lv50, 999999 coins/gems, all 9 areas unlocked, Radiant, test account)",
    )
    stat_group.add_argument("--diamonds", type=int, default=None, help="Diamonds to add (or exact value with --set/--cheat)")
    stat_group.add_argument("--coins", type=int, default=None, help="Coins to add (or exact value with --set/--cheat)")
    stat_group.add_argument("--hp", type=int, default=None, help="Set current HP and survival HP")
    stat_group.add_argument("--max-hp", dest="max_hp", type=int, default=None, help="Set max HP")
    stat_group.add_argument("--level", type=int, default=None, help="Set level")
    stat_group.add_argument("--xp", type=int, default=None, help="Set XP")
    stat_group.add_argument("--stat-points", dest="stat_points", type=int, default=None, help="Set unspent stat points")
    stat_group.add_argument("--str", dest="stat_str", type=int, default=None, help="Set STR")
    stat_group.add_argument("--dex", dest="stat_dex", type=int, default=None, help="Set DEX")
    stat_group.add_argument("--def", dest="stat_def", type=int, default=None, help="Set DEF")
    stat_group.add_argument("--vit", dest="stat_vit", type=int, default=None, help="Set VIT")
    stat_group.add_argument(
        "--area",
        "--highest-area-cleared",
        dest="area",
        type=int,
        default=None,
        help="Set highest_area_cleared (0-9)",
    )
    stat_group.add_argument("--league", type=str, default=None, help="Set league (e.g. bronze, silver, gold, radiant)")
    stat_group.add_argument(
        "--test-account",
        dest="test_account",
        choices=("true", "false"),
        default=None,
        help="Mark or unmark account as test/dev account",
    )
    stat_group.add_argument(
        "--unlock-stages",
        dest="unlock_stages",
        action="store_true",
        help="Create cleared UserStageProgress rows through highest_area_cleared",
    )
    stat_group.add_argument("--set", action="store_true", help="Set exact diamonds/coins instead of adding")
    return parser


def main() -> None:
    parser = build_parser()
    args = parser.parse_args()
    try:
        if args.mode == "db":
            asyncio.run(run_db_mode(args))
        else:
            run_api_mode(args)
    except RuntimeError as exc:
        print(f"Error: {exc}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
