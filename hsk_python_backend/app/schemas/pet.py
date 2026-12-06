"""
Pydantic schemas for Pet and Tamagotchi mechanics.
"""
from typing import Optional
from pydantic import BaseModel, Field


class PetResponse(BaseModel):
    id: int
    name: str
    pet_type: str
    rarity: str
    buff_type: str
    buff_title: str | None = None
    buff_description: str | None = None
    affection: float
    is_active: bool
    sprite_key: str

    class Config:
        from_attributes = True


class PetListResponse(BaseModel):
    pets: list[PetResponse]
    active_pet: Optional[PetResponse] = None


class TreasureDivePickRequest(BaseModel):
    game_token: str
    chest_index: int = Field(..., ge=0, le=2, description="Chest index 0, 1, or 2")


class TreasureDiveCashoutRequest(BaseModel):
    game_token: str


class TreasureDiveStateResponse(BaseModel):
    game_token: Optional[str] = None
    status: str  # "playing", "cashed_out", "trapped", "jackpot"
    floor: int
    max_floors: int = 4
    stake_coins: int = 10
    current_payout_coins: int = 0
    current_affection_reward: float = 0.0
    next_payout_coins: int = 0
    next_affection_reward: float = 0.0
    revealed_trap_index: Optional[int] = None
    picked_chest_index: Optional[int] = None
    coins_delta: int = 0
    remaining_coins: int = 0
    affection_delta: float = 0.0
    current_affection: float = 0.0
    message: str = ""


class BlackjackActionRequest(BaseModel):
    game_token: str


class BlackjackStateResponse(BaseModel):
    game_token: Optional[str] = None
    status: str  # "playing", "player_win", "pet_win", "push", "player_bust"
    player_cards: list[str]
    dealer_cards: list[str]
    player_score: int
    dealer_score: int
    bet_coins: int
    coins_delta: int
    remaining_coins: int
    affection_gained: float
    current_affection: float
    message: str


class FeedPetRequest(BaseModel):
    food_id: Optional[str] = None


class FeedPetResponse(BaseModel):
    success: bool
    affection_gained: float
    current_affection: float
    hp_healed: int
    current_player_hp: int
    message: str


class BlackjackSettleRequest(BaseModel):
    round_id: str = Field(..., min_length=6, max_length=64)
    player_cards: list[str] = Field(..., min_length=2, max_length=11)
    dealer_cards: list[str] = Field(..., min_length=2, max_length=11)
    outcome: str = Field(..., pattern=r"^(player_win|pet_win|push|player_bust)$")


class TreasureDiveSettleRequest(BaseModel):
    round_id: str = Field(..., min_length=6, max_length=64)
    trap_indices: list[int] = Field(..., min_length=4, max_length=4)
    picked_chests: list[int] = Field(..., min_length=1, max_length=4)
    outcome: str = Field(..., pattern=r"^(cashed_out|jackpot|trapped)$")
