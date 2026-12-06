package com.faldo.hsk_quest.data.model

import com.google.gson.annotations.SerializedName

data class PetItem(
    val id: Int,
    val name: String,
    @SerializedName("pet_type") val petType: String,
    val rarity: String,
    @SerializedName("buff_type") val buffType: String,
    @SerializedName("buff_title") val buffTitle: String? = null,
    @SerializedName("buff_description") val buffDescription: String? = null,
    val affection: Float,
    @SerializedName("is_active") val isActive: Boolean,
    @SerializedName("sprite_key") val spriteKey: String,
) {
    val isSleeping: Boolean get() = affection < 25f
}

data class PetListResponse(
    val pets: List<PetItem>,
    @SerializedName("active_pet") val activePet: PetItem?,
)

data class TreasureDivePickRequest(
    @SerializedName("game_token") val gameToken: String,
    @SerializedName("chest_index") val chestIndex: Int,
)

data class TreasureDiveCashoutRequest(
    @SerializedName("game_token") val gameToken: String,
)

data class TreasureDiveStateResponse(
    @SerializedName("game_token") val gameToken: String? = null,
    val status: String,
    val floor: Int,
    @SerializedName("max_floors") val maxFloors: Int = 4,
    @SerializedName("stake_coins") val stakeCoins: Int = 10,
    @SerializedName("current_payout_coins") val currentPayoutCoins: Int = 0,
    @SerializedName("current_affection_reward") val currentAffectionReward: Float = 0f,
    @SerializedName("next_payout_coins") val nextPayoutCoins: Int = 0,
    @SerializedName("next_affection_reward") val nextAffectionReward: Float = 0f,
    @SerializedName("revealed_trap_index") val revealedTrapIndex: Int? = null,
    @SerializedName("picked_chest_index") val pickedChestIndex: Int? = null,
    @SerializedName("coins_delta") val coinsDelta: Int = 0,
    @SerializedName("remaining_coins") val remainingCoins: Int = 0,
    @SerializedName("affection_delta") val affectionDelta: Float = 0f,
    @SerializedName("current_affection") val currentAffection: Float = 0f,
    val message: String = "",
)

data class BlackjackActionRequest(
    @SerializedName("game_token") val gameToken: String,
)

data class BlackjackStateResponse(
    @SerializedName("game_token") val gameToken: String? = null,
    val status: String,
    @SerializedName("player_cards") val playerCards: List<String>,
    @SerializedName("dealer_cards") val dealerCards: List<String>,
    @SerializedName("player_score") val playerScore: Int,
    @SerializedName("dealer_score") val dealerScore: Int,
    @SerializedName("bet_coins") val betCoins: Int,
    @SerializedName("coins_delta") val coinsDelta: Int,
    @SerializedName("remaining_coins") val remainingCoins: Int,
    @SerializedName("affection_gained") val affectionGained: Float,
    @SerializedName("current_affection") val currentAffection: Float,
    val message: String,
)

data class FeedPetRequest(
    @SerializedName("food_id") val foodId: String? = null,
)

data class FeedPetResponse(
    val success: Boolean,
    @SerializedName("affection_gained") val affectionGained: Float,
    @SerializedName("current_affection") val currentAffection: Float,
    @SerializedName("hp_healed") val hpHealed: Int,
    @SerializedName("current_player_hp") val currentPlayerHp: Int,
    val message: String,
)

data class BlackjackSettleRequest(
    @SerializedName("round_id") val roundId: String,
    @SerializedName("player_cards") val playerCards: List<String>,
    @SerializedName("dealer_cards") val dealerCards: List<String>,
    val outcome: String,
)

data class TreasureDiveSettleRequest(
    @SerializedName("round_id") val roundId: String,
    @SerializedName("trap_indices") val trapIndices: List<Int>,
    @SerializedName("picked_chests") val pickedChests: List<Int>,
    val outcome: String,
)
