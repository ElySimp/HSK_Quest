package com.faldo.hsk_quest.data.model

import com.google.gson.annotations.SerializedName

/**
 * Player stats as returned by GET /api/player/me (PlayerStatsResponse).
 */
data class PlayerStats(
    val level: Int,
    val xp: Int,
    @SerializedName("xp_to_next_level") val xpToNextLevel: Int,
    @SerializedName("unspent_stat_points") val unspentStatPoints: Int,
    @SerializedName("stat_str") val statStr: Int,
    @SerializedName("stat_dex") val statDex: Int,
    @SerializedName("stat_def") val statDef: Int,
    @SerializedName("stat_vit") val statVit: Int,
    val hp: Int,
    @SerializedName("max_hp") val maxHp: Int,
    @SerializedName("survival_hp") val survivalHp: Int,
    val coins: Int,
    val diamonds: Int,
    val league: String,
    @SerializedName("highest_area_cleared") val highestAreaCleared: Int,
)

/**
 * Persisted World Map stage completion synced from GET /api/player/me.
 */
data class ClearedStageDto(
    @SerializedName("area_id") val areaId: Int,
    @SerializedName("monster_type") val monsterType: String,
    @SerializedName("stage_index") val stageIndex: Int,
    val stars: Int = 3,
    @SerializedName("highest_damage") val highestDamage: Int = 0,
)

/**
 * Full player profile as returned by GET /api/player/me (PlayerProfileResponse).
 */
data class Player(
    @SerializedName("user_id") val userId: Int,
    val username: String,
    @SerializedName("hsk_target") val hskTarget: Int,
    @SerializedName("is_test_account") val isTestAccount: Boolean = false,
    @SerializedName("avatar_url") val avatarUrl: String? = null,
    val stats: PlayerStats,
    @SerializedName("cleared_stages") val clearedStages: List<ClearedStageDto>? = null,
)

typealias PlayerProfileResponse = Player

data class DevModeVerifyRequest(
    val passcode: String,
)

data class DevModeVerifyResponse(
    @SerializedName("dev_mode_unlocked") val devModeUnlocked: Boolean,
    @SerializedName("is_test_account") val isTestAccount: Boolean,
    val message: String,
)

/**
 * Request body for PUT /api/player/profile.
 */
data class UpdateProfileRequest(
    val username: String? = null,
    @SerializedName("hsk_target") val hskTarget: Int? = null,
)

/** Stats that can receive allocated points on level-up. */
enum class StatType(val apiName: String) {
    STR("str"),
    DEX("dex"),
    DEF("def"),
    VIT("vit"),
}
