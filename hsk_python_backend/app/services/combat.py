"""
Combat service — game engine calculations.
XP, damage, leveling, monster scaling, and diminishing returns.
"""
import math


SOFT_COMBAT_LEVEL_CAP = 1000
ENDLESS_LEVEL_UP_DIAMONDS = 15


def xp_to_next_level(current_level: int) -> int:
    """Fast early-game XP curve with smooth logarithmic tail past Lv 100."""
    lvl = max(1, int(current_level or 1))
    if lvl <= 20:
        return 50 + (lvl - 1) * 25
    if lvl <= 100:
        return 525 + (lvl - 20) * 15
    return 1725 + int(250 * math.log(lvl / 100.0))


def calculate_base_damage(stat_str: int) -> int:
    """Base damage = 15 + (STR * 1)"""
    return 15 + max(0, int(stat_str))


def calculate_critical_multiplier(stat_dex: int) -> float:
    """Asymptotic critical hit multiplier = 150% + 150% * (DEX / (DEX + 300))."""
    dex = max(0, int(stat_dex))
    return 1.50 + 1.50 * (dex / (dex + 300.0))


def calculate_def_reduction_ratio(stat_def: int) -> float:
    """Percentage damage reduction without hard ceiling: DEF / (DEF + 220)."""
    defense = max(0, int(stat_def))
    return defense / (defense + 220.0)


def calculate_defense_reduction(monster_def: int, stat_def: int) -> int:
    """Legacy monster defense subtraction helper retained for unit compatibility."""
    return max(0, int(round(monster_def - (stat_def * 0.5))))


def calculate_final_damage(
    stat_str: int,
    stat_dex: int,
    monster_def: int,
    is_critical: bool,
    has_damage_boost: bool = False,
    damage_bonus_pct: int = 0,
    crit_damage_bonus_pct: int = 0,
    first_strike_bonus_pct: int = 0,
    monster_max_hp: int | None = None,
) -> int:
    """
    Full damage calculation capped at 20% of monster Max HP when [monster_max_hp] is given.
    """
    base = calculate_base_damage(stat_str)
    raw = max(1, base - max(0, int(monster_def)))

    crit_mult = calculate_critical_multiplier(stat_dex) if is_critical else 1.0
    if is_critical and crit_damage_bonus_pct > 0:
        crit_mult += crit_damage_bonus_pct / 100.0

    effective_dmg_pct = damage_bonus_pct if damage_bonus_pct > 0 else (15 if has_damage_boost else 0)
    pet_mult = 1.0 + (effective_dmg_pct / 100.0)
    if first_strike_bonus_pct > 0:
        pet_mult *= 1.0 + (first_strike_bonus_pct / 100.0)

    dmg = int(raw * crit_mult * pet_mult)
    if monster_max_hp is not None and monster_max_hp > 0:
        dmg = min(dmg, max(1, int(round(monster_max_hp * 0.20))))
    return dmg


def calculate_max_hp(stat_vit: int, level: int = 1) -> int:
    """Max HP = 100 + (min(Level - 1, 999) * 5) + (VIT * 5)."""
    level_bonus_steps = min(max(0, int(level) - 1), SOFT_COMBAT_LEVEL_CAP - 1)
    return 100 + (level_bonus_steps * 5) + (max(0, int(stat_vit)) * 5)


def calculate_monster_damage(
    monster_base_dmg: int,
    player_stat_def: int,
) -> int:
    """Damage monster deals to player after percentage DEF reduction, floored at 2 HP."""
    reduction = calculate_def_reduction_ratio(player_stat_def)
    reduced = monster_base_dmg * (1.0 - reduction)
    return max(2, int(round(reduced)))


# ---------------------------------------------------------------------------
# Monster stat templates per area (HSK level)
# ---------------------------------------------------------------------------
MONSTER_BASE_STATS = {
    # area_id: {"hp": ..., "def": ..., "dmg": ..., "xp_reward": ..., "coin_reward": ...}
    1: {"hp": 80, "def": 1, "dmg": 12, "xp_reward": 20, "coin_reward": 15},
    2: {"hp": 140, "def": 3, "dmg": 18, "xp_reward": 35, "coin_reward": 25},
    3: {"hp": 230, "def": 5, "dmg": 26, "xp_reward": 55, "coin_reward": 40},
    4: {"hp": 360, "def": 8, "dmg": 36, "xp_reward": 80, "coin_reward": 60},
    5: {"hp": 540, "def": 11, "dmg": 48, "xp_reward": 115, "coin_reward": 85},
    6: {"hp": 780, "def": 15, "dmg": 64, "xp_reward": 160, "coin_reward": 120},
    7: {"hp": 1080, "def": 20, "dmg": 85, "xp_reward": 300, "coin_reward": 165},
    8: {"hp": 1450, "def": 26, "dmg": 115, "xp_reward": 450, "coin_reward": 225},
    9: {"hp": 1950, "def": 34, "dmg": 155, "xp_reward": 650, "coin_reward": 320},
}

# Elite multipliers
ELITE_HP_MULT = 2.2
ELITE_DMG_MULT = 2.5
ELITE_REWARD_MULT = 2.5

# Boss multipliers
BOSS_HP_MULT = 4.5
BOSS_DMG_MULT = 4.2
BOSS_REWARD_MULT = 6.0

# Global 60% monster damage nerf (monsters deal 40% of template damage)
MONSTER_DAMAGE_NERF_MULTIPLIER = 0.40


def stage_step_multiplier(stage_index: int) -> float:
    """
    Progressive scaling for stages 1..4 within an area:
    Stage 1 = 1.00x, Stage 2 = 1.18x, Stage 3 = 1.36x, Stage 4 = 1.54x.
    """
    clamped = max(1, min(4, stage_index))
    return 1.0 + 0.18 * (clamped - 1)


def get_monster_stats(area_id: int, monster_type: str, stage_index: int = 1) -> dict:
    """Get monster stats for a given area, type, and sub-stage index (1..4)."""
    base = MONSTER_BASE_STATS.get(area_id, MONSTER_BASE_STATS[1]).copy()
    step_mult = 1.0 if monster_type == "boss" else stage_step_multiplier(stage_index)

    if monster_type == "elite":
        base["hp"] = int(base["hp"] * ELITE_HP_MULT * step_mult)
        base["dmg"] = max(1, int(base["dmg"] * ELITE_DMG_MULT * step_mult * MONSTER_DAMAGE_NERF_MULTIPLIER))
        base["xp_reward"] = int(base["xp_reward"] * ELITE_REWARD_MULT * step_mult)
        base["coin_reward"] = int(base["coin_reward"] * ELITE_REWARD_MULT * step_mult)
    elif monster_type == "boss":
        base["hp"] = int(base["hp"] * BOSS_HP_MULT)
        base["dmg"] = max(1, int(base["dmg"] * BOSS_DMG_MULT * MONSTER_DAMAGE_NERF_MULTIPLIER))
        base["xp_reward"] = int(base["xp_reward"] * BOSS_REWARD_MULT)
        base["coin_reward"] = int(base["coin_reward"] * BOSS_REWARD_MULT)
    else:
        base["hp"] = int(base["hp"] * step_mult)
        base["dmg"] = max(1, int(base["dmg"] * step_mult * MONSTER_DAMAGE_NERF_MULTIPLIER))
        base["xp_reward"] = int(base["xp_reward"] * step_mult)
        base["coin_reward"] = int(base["coin_reward"] * step_mult)

    return base


# ---------------------------------------------------------------------------
# Diminishing returns for farming same monster
# ---------------------------------------------------------------------------
def diminishing_returns_multiplier(consecutive_kills: int) -> float:
    """
    Reduce XP/coins for farming the same monster repeatedly.
    1st kill = 100%, 2nd = 90%, 3rd = 75%, 4th = 55%, 5th+ = 30%
    """
    tiers = [1.0, 0.9, 0.75, 0.55, 0.30]
    idx = min(consecutive_kills, len(tiers) - 1)
    return tiers[idx]
