package com.faldo.hsk_quest.util

/**
 * Game-wide constants shared by the engine and UI.
 * Values mirror hsk_python_backend/app/services/combat.py.
 */
object Constants {
    const val HSK_MIN_LEVEL = 1
    const val HSK_MAX_LEVEL = 9

    // Splash
    const val SPLASH_MIN_DURATION_MS = 450L

    // Combat & Leveling
    const val BASE_DAMAGE = 15
    const val DAMAGE_PER_STR = 1
    const val BASE_CRIT_MULTIPLIER = 1.50
    const val DEX_CURVE_BONUS = 1.50
    const val DEX_CURVE_SCALE = 300.0
    const val CRIT_PER_DEX = 0.0025 // Legacy constant retained for test references
    const val DEF_CURVE_SCALE = 220.0
    const val DEF_REDUCTION_PER_POINT = 0.5 // Legacy constant retained for test references
    const val MONSTER_MIN_DAMAGE = 2.0
    const val PLAYER_HIT_MAX_MONSTER_HP_RATIO = 0.20
    const val DEATH_PENALTY_REWARD_MULTIPLIER = 1.50
    const val SOFT_COMBAT_LEVEL_CAP = 1000
    const val ENDLESS_LEVEL_UP_DIAMONDS = 15
    const val BASE_MAX_HP = 100
    const val HP_PER_LEVEL = 5
    const val HP_PER_VIT = 5
    const val MONSTER_DAMAGE_NERF_MULTIPLIER = 0.40

    // Critical-hit answer window
    const val CRIT_WINDOW_MS = 2_000L
    const val CRIT_WINDOW_TIME_EXTENDER_MS = 5_000L

    // Pet Buffs
    const val PET_AFFECTION_AWAKE_THRESHOLD = 25f
    const val PET_DAMAGE_BOOST_MULTIPLIER = 1.15

    // Stage scaling: +18% per stage index (1..4)
    const val STAGE_STEP_SCALING = 0.18

    // XP curve: 100 x Level^1.2
    const val XP_BASE = 100.0
    const val XP_EXPONENT = 1.2

    // Area layout
    const val NORMAL_MONSTERS_PER_AREA = 4
    const val ELITE_MONSTERS_PER_AREA = 4

    // Economy
    const val GACHA_PULL_COST_DIAMONDS = 100

    // Username rule (mirrors backend RegisterRequest)
    val USERNAME_REGEX = Regex("^[a-zA-Z0-9_]{3,50}$")
    const val PASSWORD_MIN_LENGTH = 6
}
