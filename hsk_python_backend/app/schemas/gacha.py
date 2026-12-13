"""
Pydantic schemas for Gacha Summoning Altar.
"""
from pydantic import BaseModel
from app.schemas.pet import PetResponse


class GachaRatesResponse(BaseModel):
    common_rate: float = 0.7799
    rare_rate: float = 0.165
    epic_rate: float = 0.05
    legendary_rate: float = 0.005
    secret_rate: float = 0.0001
    active_total_rate: float = 0.9999
    cost_single: int = 100
    cost_ten: int = 900


class GachaPullResponse(BaseModel):
    success: bool
    pet: PetResponse
    remaining_diamonds: int
    is_new_companion: bool
    message: str
    duplicate_coins_awarded: int = 0
    duplicate_diamonds_awarded: int = 0


class GachaMultiPullResponse(BaseModel):
    success: bool
    pets: list[PetResponse]
    remaining_diamonds: int
    highest_rarity: str
    message: str
    duplicate_coins_awarded: int = 0
    duplicate_diamonds_awarded: int = 0
