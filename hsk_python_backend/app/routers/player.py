"""
Player router — /api/player endpoints for stats, profile and daily rewards.
"""
from datetime import date, timedelta
import secrets
import time

from fastapi import APIRouter, Depends, File, HTTPException, Response, UploadFile, status
from pydantic import BaseModel
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.config import get_settings
from app.database import get_db
from app.models.user import User
from app.models.player import PlayerStats
from app.models.battle import UserStageProgress
from app.models.daily import DailyClaim
from app.schemas.player import (
    PlayerStatsResponse,
    ClearedStageItem,
    AllocateStatRequest,
    AllocateStatsBatchRequest,
    UpdateProfileRequest,
    PlayerProfileResponse,
    DevModeVerifyRequest,
    DevModeVerifyResponse,
    DailyStatusResponse,
    DailyClaimResponse,
)
from app.routers.admin import verify_admin_key
from app.services.combat import xp_to_next_level, calculate_max_hp
from app.services.quest_service import record_quest_progress
from app.utils.security import get_current_user_id

router = APIRouter(prefix="/api/player", tags=["Player"])

# Daily reward: base coins + bonus per consecutive day (bonus capped at 7-day streak)
DAILY_BASE_COINS = 50
DAILY_STREAK_BONUS = 10
DAILY_MAX_STREAK_BONUS_DAYS = 7
MAX_AVATAR_BYTES = 262_144  # 256 KB


def _detect_image_mime(data: bytes) -> str | None:
    """Sniff canonical image MIME type from magic bytes."""
    if len(data) >= 3 and data[:3] == b"\xff\xd8\xff":
        return "image/jpeg"
    if len(data) >= 8 and data[:8] == b"\x89PNG\r\n\x1a\n":
        return "image/png"
    if len(data) >= 12 and data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "image/webp"
    return None


def _build_stats_response(stats: PlayerStats) -> PlayerStatsResponse:
    """Build serialized PlayerStatsResponse from a PlayerStats ORM row."""
    return PlayerStatsResponse(
        level=stats.level,
        xp=stats.xp,
        xp_to_next_level=xp_to_next_level(stats.level),
        unspent_stat_points=stats.unspent_stat_points,
        stat_str=stats.stat_str,
        stat_dex=stats.stat_dex,
        stat_def=stats.stat_def,
        stat_vit=stats.stat_vit,
        hp=stats.hp,
        max_hp=stats.max_hp,
        survival_hp=stats.hp,
        coins=stats.coins,
        diamonds=stats.diamonds,
        league=stats.league,
        highest_area_cleared=stats.highest_area_cleared,
    )


async def _load_cleared_stages(db: AsyncSession, user_id: int) -> list[ClearedStageItem]:
    """Load all permanently cleared World Map stages for this user."""
    res = await db.execute(
        select(UserStageProgress)
        .where(UserStageProgress.user_id == user_id)
        .order_by(
            UserStageProgress.area_id.asc(),
            UserStageProgress.monster_type.asc(),
            UserStageProgress.stage_index.asc(),
        )
    )
    return [ClearedStageItem.model_validate(row) for row in res.scalars().all()]


def _build_profile_response(
    user: User,
    stats: PlayerStats,
    cleared_stages: list[ClearedStageItem] | None = None,
) -> PlayerProfileResponse:
    """Assemble PlayerProfileResponse from ORM User + PlayerStats rows."""
    return PlayerProfileResponse(
        user_id=user.id,
        username=user.username,
        hsk_target=user.hsk_target,
        is_test_account=bool(user.is_test_account),
        avatar_url=user.avatar_url,
        stats=_build_stats_response(stats),
        cleared_stages=cleared_stages or [],
    )


@router.get("/me", response_model=PlayerProfileResponse)
async def get_profile(
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """Get current player profile with stats."""
    result = await db.execute(
        select(User, PlayerStats)
        .outerjoin(PlayerStats, PlayerStats.user_id == User.id)
        .where(User.id == user_id)
    )
    row = result.first()
    if not row:
        raise HTTPException(status_code=404, detail="User not found")
    user, stats = row
    if not stats:
        raise HTTPException(status_code=404, detail="Player stats not found")

    # Sync level-based Max HP bonus (+5 per level) for existing accounts
    expected_max_hp = calculate_max_hp(stats.stat_vit, stats.level)
    if stats.max_hp < expected_max_hp:
        hp_delta = expected_max_hp - stats.max_hp
        stats.max_hp = expected_max_hp
        stats.hp = min(stats.max_hp, stats.hp + hp_delta)
        stats.survival_hp = stats.hp
        await db.flush()

    cleared_stages = await _load_cleared_stages(db, user.id)
    return _build_profile_response(user, stats, cleared_stages)


@router.put("/profile", response_model=PlayerProfileResponse)
async def update_profile(
    request: UpdateProfileRequest,
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """Update current player's username and/or target HSK level."""
    result = await db.execute(select(User).where(User.id == user_id))
    current_user = result.scalar_one_or_none()
    if not current_user:
        raise HTTPException(status_code=404, detail="User not found")

    if request.username is not None:
        new_username = request.username.strip()
        if len(new_username) < 2 or len(new_username) > 50:
            raise HTTPException(
                status_code=400,
                detail="Username must be between 2 and 50 characters.",
            )
        if new_username != current_user.username:
            existing = await db.execute(
                select(User).where(
                    User.username == new_username,
                    User.id != current_user.id,
                )
            )
            if existing.scalar_one_or_none() is not None:
                raise HTTPException(
                    status_code=status.HTTP_409_CONFLICT,
                    detail=f"Username '{new_username}' is already taken.",
                )
            current_user.username = new_username

    if request.hsk_target is not None:
        if not (1 <= request.hsk_target <= 9):
            raise HTTPException(
                status_code=400,
                detail="HSK target must be between 1 and 9.",
            )
        current_user.hsk_target = request.hsk_target

    stats_res = await db.execute(
        select(PlayerStats).where(PlayerStats.user_id == current_user.id)
    )
    stats = stats_res.scalar_one_or_none()
    if not stats:
        raise HTTPException(status_code=404, detail="Player stats not found")

    await db.commit()
    await db.refresh(current_user)

    cleared_stages = await _load_cleared_stages(db, current_user.id)
    return _build_profile_response(current_user, stats, cleared_stages)


@router.post("/avatar", response_model=PlayerProfileResponse)
async def upload_avatar(
    file: UploadFile = File(...),
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """Upload and store a compressed profile picture (JPEG, PNG, or WebP up to 256 KB)."""
    data = await file.read(MAX_AVATAR_BYTES + 1)
    if not data:
        raise HTTPException(status_code=400, detail="Uploaded avatar image is empty.")
    if len(data) > MAX_AVATAR_BYTES:
        raise HTTPException(
            status_code=413,
            detail="Avatar image exceeds 256 KB limit. Please pick a smaller image.",
        )

    detected_mime = _detect_image_mime(data)
    if detected_mime is None:
        raise HTTPException(
            status_code=400,
            detail="Unsupported image format. Please use JPEG, PNG, or WebP.",
        )

    result = await db.execute(
        select(User, PlayerStats)
        .outerjoin(PlayerStats, PlayerStats.user_id == User.id)
        .where(User.id == user_id)
    )
    row = result.first()
    if not row or not row[1]:
        raise HTTPException(status_code=404, detail="Player profile not found")
    current_user, stats = row

    current_user.avatar_data = data
    current_user.avatar_mime = detected_mime
    current_user.avatar_url = f"/api/player/avatar/{current_user.id}?v={int(time.time())}"
    await db.commit()
    await db.refresh(current_user)
    cleared_stages = await _load_cleared_stages(db, current_user.id)
    return _build_profile_response(current_user, stats, cleared_stages)


@router.delete("/avatar", response_model=PlayerProfileResponse)
async def delete_avatar(
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """Remove the player's custom profile picture."""
    result = await db.execute(
        select(User, PlayerStats)
        .outerjoin(PlayerStats, PlayerStats.user_id == User.id)
        .where(User.id == user_id)
    )
    row = result.first()
    if not row or not row[1]:
        raise HTTPException(status_code=404, detail="Player profile not found")
    current_user, stats = row

    current_user.avatar_data = None
    current_user.avatar_mime = None
    current_user.avatar_url = None
    await db.commit()
    await db.refresh(current_user)
    cleared_stages = await _load_cleared_stages(db, current_user.id)
    return _build_profile_response(current_user, stats, cleared_stages)


@router.get("/avatar/{target_user_id}")
async def get_player_avatar(
    target_user_id: int,
    db: AsyncSession = Depends(get_db),
):
    """Serve stored avatar bytes for any user (consumed by Glide with cache-busting query)."""
    result = await db.execute(
        select(User.avatar_data, User.avatar_mime).where(User.id == target_user_id)
    )
    row = result.first()
    if not row or not row[0]:
        raise HTTPException(status_code=404, detail="Avatar not found")
    return Response(
        content=bytes(row[0]),
        media_type=row[1] or "image/jpeg",
        headers={"Cache-Control": "public, max-age=86400"},
    )


@router.post("/dev-mode/verify", response_model=DevModeVerifyResponse)
async def verify_dev_mode(
    body: DevModeVerifyRequest,
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """
    Verify developer passcode server-side and mark the authenticated account as a test account.
    Regular players never see Research & Developer Mode unless verified or flagged by an admin.
    """
    expected_passcode = get_settings().DEV_MODE_PASSCODE
    if not secrets.compare_digest(body.passcode.strip(), expected_passcode):
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Invalid developer passcode",
        )

    result = await db.execute(select(User).where(User.id == user_id))
    user = result.scalar_one_or_none()
    if not user:
        raise HTTPException(status_code=404, detail="User not found")

    user.is_test_account = True
    await db.commit()
    return DevModeVerifyResponse(
        dev_mode_unlocked=True,
        is_test_account=True,
        message="Research & Developer Mode unlocked for this account.",
    )


@router.post("/dev-mode/exit", response_model=DevModeVerifyResponse)
async def exit_dev_mode(
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """
    Revoke test-account status for the authenticated user so Research & Developer Mode
    requires re-entering the developer passcode on future sessions or devices.
    """
    result = await db.execute(select(User).where(User.id == user_id))
    user = result.scalar_one_or_none()
    if not user:
        raise HTTPException(status_code=404, detail="User not found")

    user.is_test_account = False
    await db.commit()
    return DevModeVerifyResponse(
        dev_mode_unlocked=False,
        is_test_account=False,
        message="Exited Research & Developer Mode. Passcode required to unlock again.",
    )


async def _load_and_sync_stats(db: AsyncSession, user_id: int) -> PlayerStats:
    """Fetch PlayerStats row and ensure level-based Max HP bonus is applied."""
    result = await db.execute(
        select(PlayerStats).where(PlayerStats.user_id == user_id)
    )
    stats = result.scalar_one_or_none()
    if not stats:
        raise HTTPException(status_code=404, detail="Player stats not found")

    expected_max_hp = calculate_max_hp(stats.stat_vit, stats.level)
    if stats.max_hp < expected_max_hp:
        hp_delta = expected_max_hp - stats.max_hp
        stats.max_hp = expected_max_hp
        stats.hp = min(stats.max_hp, stats.hp + hp_delta)
        stats.survival_hp = stats.hp
        await db.flush()
    return stats


@router.post("/allocate-stat", response_model=PlayerStatsResponse)
async def allocate_stat(
    request: AllocateStatRequest,
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """
    Allocate 1 unspent stat point to STR, DEX, DEF, or VIT.

    Effects:
    - STR: +2 Raw Damage per point
    - DEX: +0.25% Critical Damage per point (base 150%)
    - DEF: -0.5 Raw Damage received per point
    - VIT: +5 Max HP per point (base 100) + restores 5 HP
    """
    stats = await _load_and_sync_stats(db, user_id)
    if stats.unspent_stat_points <= 0:
        raise HTTPException(
            status_code=400, detail="No unspent stat points available"
        )

    stat_field = f"stat_{request.stat_name}"
    setattr(stats, stat_field, getattr(stats, stat_field) + 1)
    stats.unspent_stat_points -= 1

    if request.stat_name == "vit":
        stats.max_hp = calculate_max_hp(stats.stat_vit, stats.level)
        stats.hp = min(stats.max_hp, stats.hp + 5)

    stats.survival_hp = stats.hp
    await db.flush()
    return _build_stats_response(stats)


@router.post("/allocate-stats-batch", response_model=PlayerStatsResponse)
async def allocate_stats_batch(
    request: AllocateStatsBatchRequest,
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """Allocate multiple unspent stat points across STR, DEX, DEF, and VIT atomically."""
    stats = await _load_and_sync_stats(db, user_id)
    total = request.stat_str + request.stat_dex + request.stat_def + request.stat_vit
    if total <= 0:
        raise HTTPException(
            status_code=400, detail="At least 1 stat point must be allocated"
        )
    if total > stats.unspent_stat_points:
        raise HTTPException(
            status_code=400, detail="Not enough unspent stat points available"
        )

    stats.stat_str += request.stat_str
    stats.stat_dex += request.stat_dex
    stats.stat_def += request.stat_def
    stats.stat_vit += request.stat_vit
    stats.unspent_stat_points -= total

    if request.stat_vit > 0:
        stats.max_hp = calculate_max_hp(stats.stat_vit, stats.level)
        stats.hp = min(stats.max_hp, stats.hp + (5 * request.stat_vit))

    stats.survival_hp = stats.hp
    await db.flush()
    return _build_stats_response(stats)


# ---------------------------------------------------------------------------
# Daily reward
# ---------------------------------------------------------------------------
def _daily_coins(streak: int) -> int:
    bonus_days = min(streak, DAILY_MAX_STREAK_BONUS_DAYS) - 1
    return DAILY_BASE_COINS + DAILY_STREAK_BONUS * max(0, bonus_days)


async def _latest_claim(db: AsyncSession, user_id: int) -> DailyClaim | None:
    row = await db.execute(
        select(DailyClaim)
        .where(DailyClaim.user_id == user_id)
        .order_by(DailyClaim.claim_date.desc())
        .limit(1)
    )
    return row.scalar_one_or_none()


def _next_streak(latest: DailyClaim | None, today: date) -> int:
    if latest is not None and latest.claim_date == today - timedelta(days=1):
        return latest.streak + 1
    return 1


@router.get("/daily", response_model=DailyStatusResponse)
async def daily_status(
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """Whether today's reward is claimable, the current streak and the reward amount."""
    today = date.today()
    latest = await _latest_claim(db, user_id)
    claimed_today = latest is not None and latest.claim_date == today
    streak = latest.streak if claimed_today else _next_streak(latest, today)
    return DailyStatusResponse(
        can_claim=not claimed_today,
        streak=streak,
        coins_reward=_daily_coins(streak),
    )


@router.post("/daily/claim", response_model=DailyClaimResponse)
async def claim_daily(
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """Claim today's login reward. One claim per calendar day (server date)."""
    today = date.today()
    row = (
        await db.execute(
            select(PlayerStats, DailyClaim)
            .outerjoin(DailyClaim, DailyClaim.user_id == PlayerStats.user_id)
            .where(PlayerStats.user_id == user_id)
            .order_by(DailyClaim.claim_date.desc())
            .limit(1)
        )
    ).first()
    if not row:
        raise HTTPException(status_code=404, detail="Player stats not found")

    stats, latest = row[0], row[1]
    if latest is not None and latest.claim_date == today:
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Daily reward already claimed today")

    streak = _next_streak(latest, today)
    coins = _daily_coins(streak)
    stats.coins += coins
    db.add(DailyClaim(user_id=user_id, claim_date=today, streak=streak, coins_awarded=coins))
    await record_quest_progress(db, user_id, {"daily_bounty": 1})

    return DailyClaimResponse(coins_awarded=coins, streak=streak, total_coins=stats.coins)


class AdminGrantRequest(BaseModel):
    username: str
    diamonds: int = 10000
    coins: int = 5000


@router.post("/admin/grant", tags=["Admin / Testing"], dependencies=[Depends(verify_admin_key)])
async def admin_grant_resources(
    body: AdminGrantRequest,
    db: AsyncSession = Depends(get_db),
):
    """
    Developer/Admin endpoint to grant diamonds and coins to any player.
    Can be used from Swagger UI: http://localhost:8000/docs
    """
    from app.models.user import User

    res = await db.execute(select(User).where(User.username.ilike(body.username.strip())))
    user = res.scalar_one_or_none()
    if not user:
        raise HTTPException(status_code=404, detail=f"User '{body.username}' not found")

    stats_res = await db.execute(select(PlayerStats).where(PlayerStats.user_id == user.id))
    stats = stats_res.scalar_one_or_none()
    if not stats:
        raise HTTPException(status_code=404, detail="Player stats not found")

    stats.diamonds += body.diamonds
    stats.coins += body.coins
    await db.commit()
    await db.refresh(stats)

    return {
        "success": True,
        "username": user.username,
        "diamonds_added": body.diamonds,
        "total_diamonds": stats.diamonds,
        "coins_added": body.coins,
        "total_coins": stats.coins,
    }


@router.get("/admin/vocab-analytics", tags=["Admin / Testing"], dependencies=[Depends(verify_admin_key)])
async def admin_vocab_analytics(
    username: str | None = None,
    hsk_level: int | None = None,
    db: AsyncSession = Depends(get_db),
):
    """
    Developer/Admin endpoint to inspect tracked vocabulary mistakes and mastery analytics.
    """
    from sqlalchemy import func
    from app.models.battle import UserVocabMastery

    count_query = select(func.count(UserVocabMastery.id))
    if hsk_level is not None:
        count_query = count_query.where(UserVocabMastery.hsk_level == hsk_level)
    total_rows = (await db.execute(count_query)).scalar() or 0

    hardest_query = (
        select(
            UserVocabMastery.hsk_level,
            UserVocabMastery.hanzi,
            UserVocabMastery.pinyin,
            UserVocabMastery.english,
            func.sum(UserVocabMastery.wrong_count).label("total_wrong"),
            func.sum(UserVocabMastery.correct_count).label("total_correct"),
            func.avg(UserVocabMastery.mastery_score).label("avg_mastery"),
        )
        .group_by(
            UserVocabMastery.hsk_level,
            UserVocabMastery.hanzi,
            UserVocabMastery.pinyin,
            UserVocabMastery.english,
        )
        .order_by(func.sum(UserVocabMastery.wrong_count).desc())
        .limit(20)
    )
    if hsk_level is not None:
        hardest_query = hardest_query.where(UserVocabMastery.hsk_level == hsk_level)

    hardest_rows = (await db.execute(hardest_query)).all()
    global_hardest_words = [
        {
            "hsk_level": r.hsk_level,
            "hanzi": r.hanzi,
            "pinyin": r.pinyin,
            "english": r.english,
            "total_wrong": int(r.total_wrong or 0),
            "total_correct": int(r.total_correct or 0),
            "avg_mastery": round(float(r.avg_mastery or 0.0), 1),
        }
        for r in hardest_rows
    ]

    user_weak_words = []
    if username:
        user_res = await db.execute(select(User).where(User.username.ilike(username.strip())))
        target_user = user_res.scalar_one_or_none()
        if target_user:
            user_query = (
                select(UserVocabMastery)
                .where(UserVocabMastery.user_id == target_user.id)
                .order_by(UserVocabMastery.mastery_score.asc(), UserVocabMastery.wrong_count.desc())
                .limit(30)
            )
            if hsk_level is not None:
                user_query = user_query.where(UserVocabMastery.hsk_level == hsk_level)
            u_rows = (await db.execute(user_query)).scalars().all()
            user_weak_words = [
                {
                    "hsk_level": w.hsk_level,
                    "hanzi": w.hanzi,
                    "pinyin": w.pinyin,
                    "english": w.english,
                    "wrong_count": w.wrong_count,
                    "correct_count": w.correct_count,
                    "correct_streak": w.correct_streak,
                    "mastery_score": w.mastery_score,
                }
                for w in u_rows
            ]

    return {
        "total_tracked_rows": int(total_rows),
        "global_hardest_words": global_hardest_words,
        "user_weak_words": user_weak_words,
    }

