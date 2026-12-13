"""
Gacha router — /api/gacha endpoints for Chinese mythological beast summoning.
Enforces duplicate fusion/coin awards so the sanctuary collection stays clean.
"""
import random
from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy import select
from sqlalchemy.ext.asyncio import AsyncSession

from app.database import get_db
from app.models.pet import Pet
from app.models.player import PlayerStats
from app.schemas.gacha import (
    GachaRatesResponse,
    GachaPullResponse,
    GachaMultiPullResponse,
)
from app.schemas.pet import PetResponse
from app.services.pet_buffs import build_pet_response
from app.utils.security import get_current_user_id

router = APIRouter(prefix="/api/gacha", tags=["Gacha"])

COST_SINGLE = 100
COST_TEN = 900

COMMON_POOL = [
    {"name": "Wood Rat (木鼠)", "pet_type": "wood_rat", "rarity": "common", "buff_type": "scavenger_nose", "sprite_key": "pet_wood_rat"},
    {"name": "Stone Rabbit (石兔)", "pet_type": "stone_rabbit", "rarity": "common", "buff_type": "earthen_guard", "sprite_key": "pet_stone_rabbit"},
    {"name": "Bamboo Panda (竹熊)", "pet_type": "bamboo_panda", "rarity": "common", "buff_type": "bamboo_vitality", "sprite_key": "pet_bamboo_panda"},
    {"name": "Golden Koi (锦鲤)", "pet_type": "golden_koi", "rarity": "common", "buff_type": "lucky_scales", "sprite_key": "pet_golden_koi"},
    {"name": "Cloud Fox Kit (云狐)", "pet_type": "cloud_fox", "rarity": "common", "buff_type": "swift_breeze", "sprite_key": "pet_cloud_fox"},
    {"name": "Money Toad (金蟾)", "pet_type": "jade_frog", "rarity": "common", "buff_type": "scholars_croak", "sprite_key": "pet_jade_frog"},
]

RARE_POOL = [
    {"name": "Guardian Fu Dog (福狮)", "pet_type": "fu_dog", "rarity": "rare", "buff_type": "temple_ward", "sprite_key": "pet_fu_dog"},
    {"name": "Celestial Sika Deer (梅花鹿)", "pet_type": "plum_deer", "rarity": "rare", "buff_type": "blossom_grace", "sprite_key": "pet_plum_deer"},
    {"name": "White Thunder Tiger (雷虎)", "pet_type": "thunder_tiger", "rarity": "rare", "buff_type": "thunder_claw", "sprite_key": "pet_thunder_tiger"},
    {"name": "Black Tortoise Xuanwu (玄武)", "pet_type": "jade_tortoise", "rarity": "rare", "buff_type": "abyssal_shell", "sprite_key": "pet_jade_tortoise"},
]

EPIC_POOL = [
    {"name": "Immortal Fire Crane (火鹤)", "pet_type": "fire_crane", "rarity": "epic", "buff_type": "crimson_inferno", "sprite_key": "pet_fire_crane"},
    {"name": "Nine-Tail Sky Fox (九尾天狐)", "pet_type": "moon_kitsune", "rarity": "epic", "buff_type": "lunar_illusion", "sprite_key": "pet_moon_kitsune"},
    {"name": "Winged Qiongqi (墨穷奇)", "pet_type": "shadow_panther", "rarity": "epic", "buff_type": "phantom_ambush", "sprite_key": "pet_shadow_panther"},
]

LEGENDARY_POOL = [
    {"name": "Azure Dragon (青龙)", "pet_type": "azure_dragon", "rarity": "legendary", "buff_type": "storm_sovereign", "sprite_key": "pet_azure_dragon"},
    {"name": "Sacred Qilin (麒麟)", "pet_type": "qilin", "rarity": "legendary", "buff_type": "auspicious_mandate", "sprite_key": "pet_qilin"},
    {"name": "Vermilion Bird (朱雀)", "pet_type": "vermilion_phoenix", "rarity": "legendary", "buff_type": "nirvana_rebirth", "sprite_key": "pet_vermilion_phoenix"},
]


# Tiered duplicate bonuses: (coins, diamonds) alongside +15 affection
DUPLICATE_REWARDS: dict[str, tuple[int, int]] = {
    "common": (30, 0),
    "rare": (90, 0),
    "epic": (200, 0),
    "legendary": (0, 400),
    "secret": (0, 1500),
}


def _roll_single_pet() -> dict:
    # Active summoning pool sums to 99.99% (0.5% Legendary, 5.0% Epic, 16.5% Rare, 77.99% Common)
    # while 0.01% Secret tier is reserved for future Secret beasts.
    roll = random.uniform(0.0, 0.9999)
    if roll < 0.005:
        return random.choice(LEGENDARY_POOL)
    elif roll < 0.055:
        return random.choice(EPIC_POOL)
    elif roll < 0.220:
        return random.choice(RARE_POOL)
    else:
        return random.choice(COMMON_POOL)


@router.get("/rates", response_model=GachaRatesResponse)
async def get_gacha_rates():
    """Returns drop rates and pull costs."""
    return GachaRatesResponse()


@router.post("/pull", response_model=GachaPullResponse)
async def pull_single_gacha(
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """
    Summon 1 pet (Cost: 100 Diamonds).
    If player already owns the beast, boosts affection (+15) and awards +40 bonus coins.
    """
    stats_res = await db.execute(
        select(PlayerStats).where(PlayerStats.user_id == user_id)
    )
    stats = stats_res.scalar_one_or_none()
    if not stats:
        raise HTTPException(status_code=404, detail="Player stats not found")

    if stats.diamonds < COST_SINGLE:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=f"Not enough diamonds. Required: {COST_SINGLE}, You have: {stats.diamonds}.",
        )

    # Deduct diamonds
    stats.diamonds -= COST_SINGLE

    template = _roll_single_pet()

    # Check if user already owns this species
    existing_pet_res = await db.execute(
        select(Pet).where(Pet.user_id == user_id, Pet.pet_type == template["pet_type"])
    )
    existing_pet = existing_pet_res.scalar_one_or_none()

    if existing_pet:
        # Tiered duplicate reward: boost affection (+15) and award coins or diamonds
        existing_pet.affection = min(100.0, existing_pet.affection + 15.0)
        dup_coins, dup_diamonds = DUPLICATE_REWARDS.get(existing_pet.rarity.lower(), (30, 0))
        stats.coins += dup_coins
        stats.diamonds += dup_diamonds
        reward_str = f"+{dup_diamonds} Gems" if dup_diamonds > 0 else f"+{dup_coins} Coins"

        return GachaPullResponse(
            success=True,
            pet=build_pet_response(existing_pet),
            remaining_diamonds=stats.diamonds,
            is_new_companion=False,
            message=f"Duplicate {existing_pet.name}! Affection +15, {reward_str} awarded!",
            duplicate_coins_awarded=dup_coins,
            duplicate_diamonds_awarded=dup_diamonds,
        )

    # Check if user currently has an active pet
    active_res = await db.execute(
        select(Pet).where(Pet.user_id == user_id, Pet.is_active == True)
    )
    has_active_pet = active_res.scalar_one_or_none() is not None

    new_pet = Pet(
        user_id=user_id,
        name=template["name"],
        pet_type=template["pet_type"],
        rarity=template["rarity"],
        buff_type=template["buff_type"],
        affection=50.0,
        is_active=not has_active_pet,  # Auto-equip if first pet!
        sprite_key=template["sprite_key"],
    )
    db.add(new_pet)
    await db.flush()

    return GachaPullResponse(
        success=True,
        pet=build_pet_response(new_pet),
        remaining_diamonds=stats.diamonds,
        is_new_companion=True,
        message=f"Summoned {new_pet.name} ({new_pet.rarity.upper()})!",
    )


@router.post("/pull-10", response_model=GachaMultiPullResponse)
async def pull_ten_gacha(
    user_id: int = Depends(get_current_user_id),
    db: AsyncSession = Depends(get_db),
):
    """
    Summon 10 pets (Cost: 900 Diamonds, 10% discount).
    Duplicates boost affection (+15) and award +40 bonus coins each.
    """
    stats_res = await db.execute(
        select(PlayerStats).where(PlayerStats.user_id == user_id)
    )
    stats = stats_res.scalar_one_or_none()
    if not stats:
        raise HTTPException(status_code=404, detail="Player stats not found")

    if stats.diamonds < COST_TEN:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=f"Not enough diamonds. Required: {COST_TEN}, You have: {stats.diamonds}.",
        )

    # Deduct diamonds
    stats.diamonds -= COST_TEN

    # Fetch all existing pets owned by user
    owned_res = await db.execute(
        select(Pet).where(Pet.user_id == user_id)
    )
    owned_pets_map = {p.pet_type: p for p in owned_res.scalars().all()}
    has_active_pet = any(p.is_active for p in owned_pets_map.values())

    result_pets = []
    rarity_ranks = {"common": 1, "rare": 2, "epic": 3, "legendary": 4, "secret": 5}
    highest_rank = 1
    duplicate_count = 0
    total_dup_coins = 0
    total_dup_diamonds = 0
    added_new_pet = False

    for i in range(10):
        template = _roll_single_pet()
        rank = rarity_ranks.get(template["rarity"], 1)
        if rank > highest_rank:
            highest_rank = rank

        pet_type = template["pet_type"]
        if pet_type in owned_pets_map:
            # Tiered duplicate reward
            p = owned_pets_map[pet_type]
            p.affection = min(100.0, p.affection + 15.0)
            dup_coins, dup_diamonds = DUPLICATE_REWARDS.get(p.rarity.lower(), (30, 0))
            stats.coins += dup_coins
            stats.diamonds += dup_diamonds
            total_dup_coins += dup_coins
            total_dup_diamonds += dup_diamonds
            duplicate_count += 1
            result_pets.append(p)
        else:
            is_first = (not has_active_pet and len(result_pets) == 0)
            p = Pet(
                user_id=user_id,
                name=template["name"],
                pet_type=template["pet_type"],
                rarity=template["rarity"],
                buff_type=template["buff_type"],
                affection=50.0,
                is_active=is_first,
                sprite_key=template["sprite_key"],
            )
            db.add(p)
            owned_pets_map[pet_type] = p
            if is_first:
                has_active_pet = True
            added_new_pet = True
            result_pets.append(p)

    if added_new_pet:
        await db.flush()

    inv_rarities = {1: "common", 2: "rare", 3: "epic", 4: "legendary", 5: "secret"}
    highest_rarity_str = inv_rarities[highest_rank]

    msg = f"10x Summon complete! Highest rarity pulled: {highest_rarity_str.upper()}."
    if duplicate_count > 0:
        parts = []
        if total_dup_coins > 0:
            parts.append(f"+{total_dup_coins} Coins")
        if total_dup_diamonds > 0:
            parts.append(f"+{total_dup_diamonds} Gems")
        bonus_desc = " & ".join(parts) if parts else "bonus rewards"
        msg += f" ({duplicate_count} duplicate(s) -> +15 Affection each & {bonus_desc}!)"

    return GachaMultiPullResponse(
        success=True,
        pets=[build_pet_response(p) for p in result_pets],
        remaining_diamonds=stats.diamonds,
        highest_rarity=highest_rarity_str,
        message=msg,
        duplicate_coins_awarded=total_dup_coins,
        duplicate_diamonds_awarded=total_dup_diamonds,
    )
