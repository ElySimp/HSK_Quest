"""
Admin Router — /api/admin endpoints and Web Dashboard for MaoCAT.

Provides full LiveOps telemetry, player progression tweaking, instant health restoration,
and automated/manual database maintenance for battle history pruning.
"""
import csv
import io
from pathlib import Path
import secrets

from fastapi import APIRouter, Depends, Header, HTTPException, Query, status
from fastapi.responses import HTMLResponse, StreamingResponse
from pydantic import BaseModel
from sqlalchemy import delete, select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import get_settings
from app.database import get_db
from app.models.battle import (
    BattleHistory,
    QuestionAttemptLog,
    UserStageProgress,
    UserVocabMastery,
    WeaknessLog,
)
from app.models.daily import DailyClaim
from app.models.inventory import Inventory
from app.models.leaderboard import Leaderboard
from app.models.pet import Pet
from app.models.player import PlayerStats
from app.models.quest import DailyQuestRecord
from app.models.user import User
from app.services.maintenance_service import (
    get_database_table_stats,
    prune_battle_history,
)

# ---------------------------------------------------------------------------
# Path resolution for the Admin Web Dashboard UI
# ---------------------------------------------------------------------------
STATIC_DIR = Path(__file__).resolve().parent.parent / "static"
ADMIN_HTML_PATH = STATIC_DIR / "admin.html"


def get_admin_html_response() -> HTMLResponse:
    """Read and serve the admin dashboard HTML file."""
    if not ADMIN_HTML_PATH.is_file():
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"Admin dashboard HTML file not found at {ADMIN_HTML_PATH}",
        )
    content = ADMIN_HTML_PATH.read_text(encoding="utf-8")
    return HTMLResponse(content=content, status_code=200)


# ---------------------------------------------------------------------------
# Main Router with prefix /api/admin
# ---------------------------------------------------------------------------
router = APIRouter(prefix="/api/admin", tags=["Admin / Testing"])

# Standalone UI router for mounting directly at GET /admin on the FastAPI app
admin_ui_router = APIRouter(tags=["Admin / Testing"])


@admin_ui_router.get("/admin", response_class=HTMLResponse, include_in_schema=False)
async def serve_admin_root_page() -> HTMLResponse:
    """Serve the Admin Web Dashboard at /admin."""
    return get_admin_html_response()


@router.get("", response_class=HTMLResponse, include_in_schema=False)
@router.get("/", response_class=HTMLResponse, include_in_schema=False)
@router.get("/ui", response_class=HTMLResponse, include_in_schema=False)
@router.get("/dashboard", response_class=HTMLResponse, include_in_schema=False)
async def serve_admin_page() -> HTMLResponse:
    """Serve the Admin Web Dashboard at /api/admin and /api/admin/ui."""
    return get_admin_html_response()


# ---------------------------------------------------------------------------
# Pydantic Schemas
# ---------------------------------------------------------------------------
class AdminPlayerItem(BaseModel):
    user_id: int
    username: str
    hsk_target: int
    is_test_account: bool = False
    level: int
    xp: int
    hp: int
    max_hp: int
    survival_hp: int
    coins: int
    diamonds: int
    stat_str: int
    stat_dex: int
    stat_def: int
    stat_vit: int
    unspent_stat_points: int
    league: str
    highest_area_cleared: int


class AdminUpdateStatsRequest(BaseModel):
    is_test_account: bool | None = None
    coins: int | None = None
    diamonds: int | None = None
    hp: int | None = None
    max_hp: int | None = None
    survival_hp: int | None = None
    level: int | None = None
    xp: int | None = None
    unspent_stat_points: int | None = None
    stat_str: int | None = None
    stat_dex: int | None = None
    stat_def: int | None = None
    stat_vit: int | None = None
    league: str | None = None
    highest_area_cleared: int | None = None
    unlock_all_stages: bool | None = None


def verify_admin_key(
    x_admin_key: str | None = Header(default=None, alias="X-Admin-Key"),
) -> str:
    """Validate admin endpoints using X-Admin-Key against ADMIN_API_KEY."""
    expected = get_settings().ADMIN_API_KEY
    if not x_admin_key or not secrets.compare_digest(x_admin_key, expected):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Invalid or missing X-Admin-Key header",
        )
    return x_admin_key


# ---------------------------------------------------------------------------
# Endpoints
# ---------------------------------------------------------------------------
@router.get("/players", response_model=list[AdminPlayerItem], dependencies=[Depends(verify_admin_key)])
async def list_all_players(
    db: AsyncSession = Depends(get_db),
) -> list[AdminPlayerItem]:
    """
    Query all registered users joined with their PlayerStats.
    Returns a comprehensive list of player progression, combat stats, and currencies.
    """
    stmt = (
        select(User, PlayerStats)
        .outerjoin(PlayerStats, PlayerStats.user_id == User.id)
        .order_by(User.id.asc())
    )
    rows = (await db.execute(stmt)).all()

    players: list[AdminPlayerItem] = []
    for user, stats in rows:
        # Fallback values if PlayerStats record is not yet initialized
        level = stats.level if stats else 1
        xp = stats.xp if stats else 0
        hp = stats.hp if stats else 100
        max_hp = stats.max_hp if stats else 100
        survival_hp = stats.survival_hp if (stats and stats.survival_hp is not None) else hp
        coins = stats.coins if stats else 0
        diamonds = stats.diamonds if stats else 0
        stat_str = stats.stat_str if stats else 0
        stat_dex = stats.stat_dex if stats else 0
        stat_def = stats.stat_def if stats else 0
        stat_vit = stats.stat_vit if stats else 0
        unspent_stat_points = stats.unspent_stat_points if stats else 0
        league = stats.league if stats else "bronze"
        highest_area_cleared = stats.highest_area_cleared if stats else 0

        players.append(
            AdminPlayerItem(
                user_id=user.id,
                username=user.username,
                hsk_target=user.hsk_target,
                is_test_account=bool(user.is_test_account),
                level=level,
                xp=xp,
                hp=hp,
                max_hp=max_hp,
                survival_hp=survival_hp,
                coins=coins,
                diamonds=diamonds,
                stat_str=stat_str,
                stat_dex=stat_dex,
                stat_def=stat_def,
                stat_vit=stat_vit,
                unspent_stat_points=unspent_stat_points,
                league=league,
                highest_area_cleared=highest_area_cleared,
            )
        )

    return players


@router.put("/players/{user_id}/stats", response_model=AdminPlayerItem, dependencies=[Depends(verify_admin_key)])
async def update_player_stats(
    user_id: int,
    body: AdminUpdateStatsRequest,
    db: AsyncSession = Depends(get_db),
) -> AdminPlayerItem:
    """
    Update PlayerStats record for a specific user_id.
    Allows modifications to currencies, HP, RPG stats, league, and area progression.
    """
    user_res = await db.execute(select(User).where(User.id == user_id))
    user = user_res.scalar_one_or_none()
    if not user:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"User with id {user_id} not found",
        )

    stats_res = await db.execute(
        select(PlayerStats).where(PlayerStats.user_id == user_id)
    )
    stats = stats_res.scalar_one_or_none()

    if not stats:
        # Create a new stats record if missing
        stats = PlayerStats(user_id=user_id)
        db.add(stats)

    # Apply provided updates with sensible bounds
    if body.is_test_account is not None:
        user.is_test_account = bool(body.is_test_account)

    if body.coins is not None:
        stats.coins = max(0, body.coins)

    if body.diamonds is not None:
        stats.diamonds = max(0, body.diamonds)

    if body.max_hp is not None:
        stats.max_hp = max(1, body.max_hp)

    if body.hp is not None:
        stats.hp = max(0, body.hp)
        if body.survival_hp is None:
            stats.survival_hp = stats.hp

    if body.survival_hp is not None:
        stats.survival_hp = max(0, body.survival_hp)

    if body.level is not None:
        stats.level = max(1, body.level)

    if body.xp is not None:
        stats.xp = max(0, body.xp)

    if body.unspent_stat_points is not None:
        stats.unspent_stat_points = max(0, body.unspent_stat_points)

    if body.stat_str is not None:
        stats.stat_str = max(0, body.stat_str)

    if body.stat_dex is not None:
        stats.stat_dex = max(0, body.stat_dex)

    if body.stat_def is not None:
        stats.stat_def = max(0, body.stat_def)

    if body.stat_vit is not None:
        stats.stat_vit = max(0, body.stat_vit)

    if body.league is not None:
        cleaned_league = body.league.strip().lower()
        if cleaned_league not in ("bronze", "silver", "gold", "radiant"):
            raise HTTPException(
                status_code=status.HTTP_400_BAD_REQUEST,
                detail="Invalid league. Must be one of: bronze, silver, gold, radiant.",
            )
        stats.league = cleaned_league

    if body.highest_area_cleared is not None:
        stats.highest_area_cleared = max(0, min(9, body.highest_area_cleared))

    if body.unlock_all_stages:
        max_area = max(1, min(9, stats.highest_area_cleared or 9))
        existing_rows = (
            await db.execute(
                select(
                    UserStageProgress.area_id,
                    UserStageProgress.monster_type,
                    UserStageProgress.stage_index,
                ).where(UserStageProgress.user_id == user_id)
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
                                user_id=user_id,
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
                        user_id=user_id,
                        area_id=area_id,
                        monster_type="boss",
                        stage_index=1,
                        stars=3,
                    )
                )

    await db.commit()
    await db.refresh(stats)

    return AdminPlayerItem(
        user_id=user.id,
        username=user.username,
        hsk_target=user.hsk_target,
        is_test_account=bool(user.is_test_account),
        level=stats.level,
        xp=stats.xp,
        hp=stats.hp,
        max_hp=stats.max_hp,
        survival_hp=stats.survival_hp if stats.survival_hp is not None else stats.hp,
        coins=stats.coins,
        diamonds=stats.diamonds,
        stat_str=stats.stat_str,
        stat_dex=stats.stat_dex,
        stat_def=stats.stat_def,
        stat_vit=stats.stat_vit,
        unspent_stat_points=stats.unspent_stat_points,
        league=stats.league,
        highest_area_cleared=stats.highest_area_cleared,
    )


@router.post("/players/{user_id}/quick-heal", dependencies=[Depends(verify_admin_key)])
async def quick_heal_player(
    user_id: int,
    db: AsyncSession = Depends(get_db),
) -> dict:
    """
    Instantly restore current HP and survival HP to max_hp for the target player.
    """
    user_res = await db.execute(select(User).where(User.id == user_id))
    user = user_res.scalar_one_or_none()
    if not user:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"User with id {user_id} not found",
        )

    stats_res = await db.execute(
        select(PlayerStats).where(PlayerStats.user_id == user_id)
    )
    stats = stats_res.scalar_one_or_none()
    if not stats:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"PlayerStats for user_id {user_id} not found",
        )

    stats.hp = stats.max_hp
    stats.survival_hp = stats.max_hp

    await db.commit()
    await db.refresh(stats)

    return {
        "success": True,
        "user_id": user.id,
        "username": user.username,
        "hp": stats.hp,
        "max_hp": stats.max_hp,
        "survival_hp": stats.survival_hp,
        "message": f"Player '{user.username}' successfully healed to {stats.hp}/{stats.max_hp} HP.",
    }


@router.delete("/players/{user_id}", dependencies=[Depends(verify_admin_key)])
async def delete_player(
    user_id: int,
    db: AsyncSession = Depends(get_db),
) -> dict:
    """Permanently delete a player account and all associated records."""
    user_res = await db.execute(select(User).where(User.id == user_id))
    user = user_res.scalar_one_or_none()
    if not user:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f"User with id {user_id} not found",
        )

    username = user.username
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
        await db.execute(delete(model).where(model.user_id == user_id))

    await db.delete(user)
    await db.commit()

    return {
        "success": True,
        "deleted_user_id": user_id,
        "username": username,
        "message": f"User '{username}' (ID {user_id}) and all associated records deleted.",
    }


@router.post("/maintenance/prune-battles", dependencies=[Depends(verify_admin_key)])
async def trigger_prune_battles(
    days: int = Query(
        default=30,
        ge=1,
        description="Retention window in days. Records older than this threshold will be pruned.",
    ),
    db: AsyncSession = Depends(get_db),
) -> dict:
    """
    Trigger automated maintenance to prune old battle_history records.
    Active weekly leaderboard records are safely preserved regardless of days requested.
    """
    return await prune_battle_history(db=db, retention_days=days)


@router.get("/maintenance/stats", dependencies=[Depends(verify_admin_key)])
async def get_maintenance_telemetry(
    db: AsyncSession = Depends(get_db),
) -> dict:
    """
    Fetch comprehensive database telemetry and row counts across all primary tables.
    """
    return await get_database_table_stats(db=db)


@router.get("/telemetry/export.csv", dependencies=[Depends(verify_admin_key)])
async def export_research_telemetry_csv(
    dataset: str = Query(
        default="attempts",
        pattern=r"^(attempts|battles)$",
        description="Select 'attempts' for question-level A/B logs or 'battles' for battle-level summary.",
    ),
    db: AsyncSession = Depends(get_db),
) -> StreamingResponse:
    """Export per-question or per-battle A/B research telemetry as downloadable CSV."""
    output = io.StringIO()
    writer = csv.writer(output)

    if dataset == "battles":
        writer.writerow([
            "battle_id",
            "user_id",
            "username",
            "is_test_account",
            "algorithm_mode",
            "client_battle_id",
            "area_id",
            "monster_id",
            "monster_type",
            "result",
            "skill_type",
            "questions_answered",
            "correct_answers",
            "accuracy",
            "damage_dealt",
            "damage_taken",
            "xp_earned",
            "coins_earned",
            "created_at",
        ])
        stmt = (
            select(BattleHistory, User.username, User.is_test_account)
            .join(User, User.id == BattleHistory.user_id)
            .order_by(BattleHistory.created_at.desc(), BattleHistory.id.desc())
        )
        rows = (await db.execute(stmt)).all()
        for battle, username, is_test_account in rows:
            accuracy = (
                round(battle.correct_answers / battle.questions_answered, 4)
                if battle.questions_answered > 0
                else 0.0
            )
            writer.writerow([
                battle.id,
                battle.user_id,
                username,
                int(bool(is_test_account)),
                battle.algorithm_mode,
                battle.client_battle_id or "",
                battle.area_id,
                battle.monster_id,
                battle.monster_type,
                battle.result,
                battle.skill_type,
                battle.questions_answered,
                battle.correct_answers,
                accuracy,
                battle.damage_dealt,
                battle.damage_taken,
                battle.xp_earned,
                battle.coins_earned,
                battle.created_at.isoformat() if battle.created_at else "",
            ])
        filename = "maocat_battles_telemetry.csv"
    else:
        writer.writerow([
            "attempt_id",
            "user_id",
            "username",
            "is_test_account",
            "battle_id",
            "algorithm_mode",
            "hsk_level",
            "hanzi",
            "question_type",
            "skill_type",
            "is_correct",
            "response_time_ms",
            "scheduler_reason",
            "monster_type",
            "battle_result",
            "created_at",
        ])
        stmt = (
            select(QuestionAttemptLog, User.username, User.is_test_account, BattleHistory.monster_type, BattleHistory.result)
            .join(User, User.id == QuestionAttemptLog.user_id)
            .outerjoin(BattleHistory, BattleHistory.id == QuestionAttemptLog.battle_id)
            .order_by(QuestionAttemptLog.created_at.desc(), QuestionAttemptLog.id.desc())
        )
        rows = (await db.execute(stmt)).all()
        for attempt, username, is_test_account, monster_type, battle_result in rows:
            writer.writerow([
                attempt.id,
                attempt.user_id,
                username,
                int(bool(is_test_account)),
                attempt.battle_id if attempt.battle_id is not None else "",
                attempt.algorithm_mode,
                attempt.hsk_level,
                attempt.hanzi,
                attempt.question_type,
                attempt.skill_type,
                int(bool(attempt.is_correct)),
                attempt.response_time_ms,
                attempt.scheduler_reason or "",
                monster_type or "",
                battle_result or "",
                attempt.created_at.isoformat() if attempt.created_at else "",
            ])
        filename = "maocat_question_attempts_telemetry.csv"

    output.seek(0)
    return StreamingResponse(
        iter([output.getvalue()]),
        media_type="text/csv; charset=utf-8",
        headers={"Content-Disposition": f'attachment; filename="{filename}"'},
    )
