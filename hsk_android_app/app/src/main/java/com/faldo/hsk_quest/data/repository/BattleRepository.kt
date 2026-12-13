package com.faldo.hsk_quest.data.repository

import com.faldo.hsk_quest.data.local.TokenManager
import com.faldo.hsk_quest.data.local.dao.PlayerDao
import com.faldo.hsk_quest.data.local.entity.PlayerEntity
import com.faldo.hsk_quest.data.model.BattleResultRequest
import com.faldo.hsk_quest.data.model.BattleResultResponse
import com.faldo.hsk_quest.data.model.MonsterType
import com.faldo.hsk_quest.data.model.SentenceEvalRequest
import com.faldo.hsk_quest.data.model.SentenceEvalResponse
import com.faldo.hsk_quest.data.remote.ApiErrorParser
import com.faldo.hsk_quest.data.remote.ApiService
import com.faldo.hsk_quest.engine.MonsterStats
import com.faldo.hsk_quest.engine.XpCalculator
import com.faldo.hsk_quest.util.Constants
import com.faldo.hsk_quest.util.Resource
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Handles submitting battle outcomes and applying server-authoritative rewards and persistent HP to local state.
 */
class BattleRepository(
    private val api: ApiService,
    private val tokenManager: TokenManager,
    private val playerDao: PlayerDao,
    private val onLocalPlayerUpdated: ((com.faldo.hsk_quest.data.model.Player) -> Unit)? = null,
) {

    data class OptimisticBattleOutcome(
        val levelUp: Boolean,
        val newLevel: Int?,
        val statPointsAvailable: Int,
        val prestigeDiamonds: Int,
    )

    sealed class BattleSubmitOutcome {
        data class Verified(val response: BattleResultResponse) : BattleSubmitOutcome()
        data class RejectedInvalid(val httpCode: Int, val reason: String) : BattleSubmitOutcome()
        data object Unauthorized : BattleSubmitOutcome()
        data class TransientFailure(val reason: String) : BattleSubmitOutcome()
    }

    suspend fun submitBattleResultStructured(
        request: BattleResultRequest,
        applyCacheUpdate: Boolean = true,
    ): BattleSubmitOutcome {
        return try {
            val response = api.submitBattleResult(request)
            val body = response.body()
            when {
                response.isSuccessful && body != null -> {
                    if (applyCacheUpdate) {
                        applyVerifiedResponseToCache(request, body)
                    }
                    BattleSubmitOutcome.Verified(body)
                }
                response.code() == 401 -> BattleSubmitOutcome.Unauthorized
                response.code() == 400 || response.code() == 422 ->
                    BattleSubmitOutcome.RejectedInvalid(response.code(), ApiErrorParser.parse(response))
                else -> BattleSubmitOutcome.TransientFailure(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            BattleSubmitOutcome.TransientFailure(AuthRepository.NETWORK_ERROR)
        } catch (e: Exception) {
            BattleSubmitOutcome.TransientFailure(e.message ?: "Unexpected sync error")
        }
    }

    suspend fun submitBattleResult(request: BattleResultRequest): Resource<BattleResultResponse> {
        return when (val outcome = submitBattleResultStructured(request, applyCacheUpdate = true)) {
            is BattleSubmitOutcome.Verified -> Resource.Success(outcome.response)
            is BattleSubmitOutcome.RejectedInvalid -> Resource.Error(outcome.reason)
            BattleSubmitOutcome.Unauthorized -> Resource.Error("Session expired")
            is BattleSubmitOutcome.TransientFailure -> Resource.Error(outcome.reason)
        }
    }

    /**
     * Requests server-side Hybrid Gemini sentence evaluation for Boss Speaking with a strict timeout.
     * Returns null when offline, unauthorized, or timed out so callers fall back seamlessly on-device.
     */
    suspend fun evaluateBossSentence(request: SentenceEvalRequest): SentenceEvalResponse? {
        return withTimeoutOrNull(6_500L) {
            runCatching {
                val response = api.evaluateBossSentence(request)
                if (response.isSuccessful) response.body() else null
            }.getOrNull()
        }
    }

    private suspend fun applyVerifiedResponseToCache(
        request: BattleResultRequest,
        body: BattleResultResponse,
    ) {
        val username = tokenManager.getUsername() ?: return
        val cached = playerDao.getByUsername(username) ?: return
        val current = cached.toModel()
        val stageIndex = max(1, request.monsterId % 10)
        val stageCoinReward = MonsterStats.create(
            request.areaId,
            MonsterType.fromApiName(request.monsterType),
            stageIndex,
        ).coinReward

        val newCoins = if (request.result == "lose") {
            val lost = min(
                current.stats.coins,
                max(0, (stageCoinReward * Constants.DEATH_PENALTY_REWARD_MULTIPLIER).roundToInt()),
            )
            max(0, current.stats.coins - lost)
        } else {
            current.stats.coins + body.coinsEarned
        }

        val xpGain = if (request.result == "win") max(0, body.xpEarned) else 0
        val xpOutcome = XpCalculator.applyXp(current.stats.level, current.stats.xp, xpGain)
        val newLevel = body.newLevel ?: xpOutcome.level
        val newHighestArea = if (request.result == "win" && request.monsterType == "boss") {
            max(current.stats.highestAreaCleared, request.areaId)
        } else {
            current.stats.highestAreaCleared
        }

        val updatedStats = current.stats.copy(
            xp = xpOutcome.xp,
            xpToNextLevel = XpCalculator.xpToNextLevel(newLevel),
            coins = newCoins,
            level = newLevel,
            unspentStatPoints = body.statPointsAvailable,
            hp = body.survivalHp,
            survivalHp = body.survivalHp,
            highestAreaCleared = newHighestArea,
        )
        val updatedPlayer = current.copy(stats = updatedStats)
        playerDao.upsert(PlayerEntity.fromModel(updatedPlayer))
        onLocalPlayerUpdated?.invoke(updatedPlayer)
    }

    /**
     * Applies optimistic rewards locally when offline or waiting on background verification.
     * Reconciled against server state when the queued submission is verified or invalidated.
     */
    suspend fun applyOptimisticLocalRewards(
        username: String,
        request: BattleResultRequest,
        estimatedXp: Int,
        estimatedCoins: Int,
        survivalHp: Int,
    ) {
        applyOptimisticLocalRewardsWithOutcome(
            username = username,
            request = request,
            estimatedXp = estimatedXp,
            estimatedCoins = estimatedCoins,
            survivalHp = survivalHp,
        )
    }

    suspend fun applyOptimisticLocalRewardsWithOutcome(
        username: String,
        request: BattleResultRequest,
        estimatedXp: Int,
        estimatedCoins: Int,
        survivalHp: Int,
    ): OptimisticBattleOutcome? {
        val cached = playerDao.getByUsername(username) ?: return null
        val current = cached.toModel()
        val stageIndex = max(1, request.monsterId % 10)
        val stageCoinReward = MonsterStats.create(
            request.areaId,
            MonsterType.fromApiName(request.monsterType),
            stageIndex,
        ).coinReward

        val newCoins = if (request.result == "lose") {
            val lost = min(
                current.stats.coins,
                max(0, (stageCoinReward * Constants.DEATH_PENALTY_REWARD_MULTIPLIER).roundToInt()),
            )
            max(0, current.stats.coins - lost)
        } else {
            current.stats.coins + max(0, estimatedCoins)
        }

        val xpGain = if (request.result == "win") max(0, estimatedXp) else 0
        val levelResult = XpCalculator.applyXp(current.stats.level, current.stats.xp, xpGain)
        var nextStatPoints = current.stats.unspentStatPoints
        for (lvl in (current.stats.level + 1)..levelResult.level) {
            if (lvl <= Constants.SOFT_COMBAT_LEVEL_CAP) {
                nextStatPoints += 2
            }
        }
        val nextDiamonds = current.stats.diamonds + levelResult.prestigeDiamonds
        val nextMaxHp = com.faldo.hsk_quest.engine.DamageCalculator.maxHp(current.stats.statVit, levelResult.level)
        val newHighestArea = if (request.result == "win" && request.monsterType == "boss") {
            max(current.stats.highestAreaCleared, request.areaId)
        } else {
            current.stats.highestAreaCleared
        }
        val updatedStats = current.stats.copy(
            level = levelResult.level,
            xp = levelResult.xp,
            xpToNextLevel = XpCalculator.xpToNextLevel(levelResult.level),
            unspentStatPoints = nextStatPoints,
            diamonds = nextDiamonds,
            maxHp = max(current.stats.maxHp, nextMaxHp),
            coins = newCoins,
            hp = survivalHp.coerceIn(1, max(1, max(current.stats.maxHp, nextMaxHp))),
            survivalHp = survivalHp.coerceIn(1, max(1, max(current.stats.maxHp, nextMaxHp))),
            highestAreaCleared = newHighestArea,
        )
        val updatedPlayer = current.copy(stats = updatedStats)
        playerDao.upsert(PlayerEntity.fromModel(updatedPlayer))
        onLocalPlayerUpdated?.invoke(updatedPlayer)
        val leveledUp = levelResult.level > current.stats.level
        return OptimisticBattleOutcome(
            levelUp = leveledUp,
            newLevel = if (leveledUp) levelResult.level else null,
            statPointsAvailable = nextStatPoints,
            prestigeDiamonds = levelResult.prestigeDiamonds,
        )
    }
}
