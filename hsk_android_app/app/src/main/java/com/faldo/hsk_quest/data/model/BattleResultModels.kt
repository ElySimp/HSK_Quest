package com.faldo.hsk_quest.data.model

import com.google.gson.annotations.SerializedName

data class VocabDeltaDto(
    val hanzi: String,
    @SerializedName("hsk_level") val hskLevel: Int = 1,
    val pinyin: String = "",
    val english: String = "",
    @SerializedName("wrong_delta") val wrongDelta: Int = 0,
    @SerializedName("correct_delta") val correctDelta: Int = 0,
)

data class QuestionAttemptDto(
    val hanzi: String,
    @SerializedName("hsk_level") val hskLevel: Int = 1,
    @SerializedName("question_type") val questionType: String = "multiple_choice",
    @SerializedName("skill_type") val skillType: String = "reading",
    @SerializedName("is_correct") val isCorrect: Boolean,
    @SerializedName("response_time_ms") val responseTimeMs: Long = 0L,
    @SerializedName("scheduler_reason") val schedulerReason: String? = null,
)

data class BattleResultRequest(
    @SerializedName("monster_id") val monsterId: Int,
    @SerializedName("area_id") val areaId: Int,
    @SerializedName("monster_type") val monsterType: String,
    val result: String,
    @SerializedName("damage_dealt") val damageDealt: Double,
    @SerializedName("damage_taken") val damageTaken: Double,
    @SerializedName("questions_answered") val questionsAnswered: Int,
    @SerializedName("correct_answers") val correctAnswers: Int,
    @SerializedName("skill_type") val skillType: String = "reading",
    @SerializedName("hp_healed_by_pet") val hpHealedByPet: Double = 0.0,
    @SerializedName("vocab_deltas") val vocabDeltas: List<VocabDeltaDto> = emptyList(),
    @SerializedName("algorithm_mode") val algorithmMode: String = "rule_based",
    @SerializedName("client_battle_id") val clientBattleId: String? = null,
    @SerializedName("question_logs") val questionLogs: List<QuestionAttemptDto> = emptyList(),
)

data class BattleResultResponse(
    val result: String,
    @SerializedName("xp_earned") val xpEarned: Int,
    @SerializedName("coins_earned") val coinsEarned: Int,
    @SerializedName("damage_dealt") val damageDealt: Double,
    @SerializedName("level_up") val levelUp: Boolean,
    @SerializedName("new_level") val newLevel: Int?,
    @SerializedName("stat_points_available") val statPointsAvailable: Int,
    @SerializedName("survival_hp") val survivalHp: Int,
    @SerializedName("lost_item") val lostItem: String?,
    @SerializedName("pet_affection_delta") val petAffectionDelta: Double = 0.0,
    @SerializedName("pet_affection") val petAffection: Double? = null,
    @SerializedName("already_processed") val alreadyProcessed: Boolean = false,
    val message: String,
)
