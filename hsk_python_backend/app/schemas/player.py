"""
Player schemas — request/response models for player stats.
"""
from typing import Optional
from pydantic import BaseModel, Field


class PlayerStatsResponse(BaseModel):
    level: int
    xp: int
    xp_to_next_level: int
    unspent_stat_points: int
    stat_str: int
    stat_dex: int
    stat_def: int
    stat_vit: int
    hp: int
    max_hp: int
    survival_hp: int
    coins: int
    diamonds: int
    league: str
    highest_area_cleared: int

    model_config = {"from_attributes": True}


class AllocateStatRequest(BaseModel):
    """Allocate a single stat point."""
    stat_name: str = Field(..., pattern=r"^(str|dex|def|vit)$")


class AllocateStatsBatchRequest(BaseModel):
    """Allocate multiple unspent stat points across STR, DEX, DEF, VIT atomically."""
    stat_str: int = Field(0, ge=0, le=999)
    stat_dex: int = Field(0, ge=0, le=999)
    stat_def: int = Field(0, ge=0, le=999)
    stat_vit: int = Field(0, ge=0, le=999)


class UpdateProfileRequest(BaseModel):
    """Update player username and/or target HSK level."""
    username: Optional[str] = Field(None, min_length=2, max_length=50)
    hsk_target: Optional[int] = Field(None, ge=1, le=9)


class ClearedStageItem(BaseModel):
    """Persisted World Map stage completion synced via /api/player/me."""
    area_id: int
    monster_type: str
    stage_index: int
    stars: int = 3
    highest_damage: int = 0

    model_config = {"from_attributes": True}


class PlayerProfileResponse(BaseModel):
    user_id: int
    username: str
    hsk_target: int
    is_test_account: bool = False
    avatar_url: Optional[str] = None
    stats: PlayerStatsResponse
    cleared_stages: list[ClearedStageItem] = Field(default_factory=list)

    model_config = {"from_attributes": True}


class DevModeVerifyRequest(BaseModel):
    """Passcode payload to unlock Research & Developer Mode for a test account."""
    passcode: str = Field(..., min_length=1, max_length=128)


class DevModeVerifyResponse(BaseModel):
    """Result of server-side developer passcode verification."""
    dev_mode_unlocked: bool
    is_test_account: bool
    message: str


class DailyStatusResponse(BaseModel):
    can_claim: bool
    streak: int
    coins_reward: int


class DailyClaimResponse(BaseModel):
    coins_awarded: int
    streak: int
    total_coins: int
