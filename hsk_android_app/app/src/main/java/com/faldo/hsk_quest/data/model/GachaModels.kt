package com.faldo.hsk_quest.data.model

import com.google.gson.annotations.SerializedName

data class GachaRatesResponse(
    @SerializedName("common_rate") val commonRate: Float = 0.7799f,
    @SerializedName("rare_rate") val rareRate: Float = 0.165f,
    @SerializedName("epic_rate") val epicRate: Float = 0.05f,
    @SerializedName("legendary_rate") val legendaryRate: Float = 0.005f,
    @SerializedName("secret_rate") val secretRate: Float = 0.0001f,
    @SerializedName("active_total_rate") val activeTotalRate: Float = 0.9999f,
    @SerializedName("cost_single") val costSingle: Int = 100,
    @SerializedName("cost_ten") val costTen: Int = 900,
)

data class GachaPullResponse(
    val success: Boolean,
    val pet: PetItem,
    @SerializedName("remaining_diamonds") val remainingDiamonds: Int,
    @SerializedName("is_new_companion") val isNewCompanion: Boolean,
    val message: String,
    @SerializedName("duplicate_coins_awarded") val duplicateCoinsAwarded: Int = 0,
    @SerializedName("duplicate_diamonds_awarded") val duplicateDiamondsAwarded: Int = 0,
)

data class GachaMultiPullResponse(
    val success: Boolean,
    val pets: List<PetItem>,
    @SerializedName("remaining_diamonds") val remainingDiamonds: Int,
    @SerializedName("highest_rarity") val highestRarity: String,
    val message: String,
    @SerializedName("duplicate_coins_awarded") val duplicateCoinsAwarded: Int = 0,
    @SerializedName("duplicate_diamonds_awarded") val duplicateDiamondsAwarded: Int = 0,
)
