package com.faldo.hsk_quest.data.repository

import com.faldo.hsk_quest.data.local.TokenManager
import com.faldo.hsk_quest.data.local.dao.PlayerDao
import com.faldo.hsk_quest.data.local.entity.PlayerEntity
import com.faldo.hsk_quest.data.model.BattleResultRequest
import com.faldo.hsk_quest.data.model.BattleResultResponse
import com.faldo.hsk_quest.data.remote.ApiErrorParser
import com.faldo.hsk_quest.data.remote.ApiService
import com.faldo.hsk_quest.engine.XpCalculator
import com.faldo.hsk_quest.util.Resource
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/**
 * Handles submitting battle outcomes and applying server-authoritative rewards and persistent HP to local state.
 */
class BattleRepository(
    private val api: ApiService,
    private val tokenManager: TokenManager,
    private val playerDao: PlayerDao,
    private val onLocalPlayerUpdated: ((com.faldo.hsk_quest.data.model.Player) -> Unit)? = null,
) {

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

    private suspend fun applyVerifiedResponseToCache(
        request: BattleResultRequest,
        body: BattleResultResponse,
    ) {
        val username = tokenManager.getUsername() ?: return
        val cached = playerDao.getByUsername(username) ?: return
        val current = cached.toModel()
        val newCoins = if (request.result == "lose") {
            val lost = min(500, (current.stats.coins * 0.10).toInt())
            max(0, current.stats.coins - lost)
        } else {
            current.stats.coins + body.coinsEarned
        }

        val newLevel = body.newLevel ?: current.stats.level
        val newHighestArea = if (request.result == "win" && request.monsterType == "boss") {
            max(current.stats.highestAreaCleared, request.areaId)
        } else {
            current.stats.highestAreaCleared
        }

        val updatedStats = current.stats.copy(
            xp = if (body.levelUp) 0 else (current.stats.xp + body.xpEarned),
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
        val cached = playerDao.getByUsername(username) ?: return
        val current = cached.toModel()
        val newCoins = if (request.result == "lose") {
            val lost = min(500, (current.stats.coins * 0.10).toInt())
            max(0, current.stats.coins - lost)
        } else {
            current.stats.coins + max(0, estimatedCoins)
        }
        val newHighestArea = if (request.result == "win" && request.monsterType == "boss") {
            max(current.stats.highestAreaCleared, request.areaId)
        } else {
            current.stats.highestAreaCleared
        }
        val updatedStats = current.stats.copy(
            xp = current.stats.xp + max(0, estimatedXp),
            coins = newCoins,
            hp = survivalHp.coerceIn(1, max(1, current.stats.maxHp)),
            survivalHp = survivalHp.coerceIn(1, max(1, current.stats.maxHp)),
            highestAreaCleared = newHighestArea,
        )
        val updatedPlayer = current.copy(stats = updatedStats)
        playerDao.upsert(PlayerEntity.fromModel(updatedPlayer))
        onLocalPlayerUpdated?.invoke(updatedPlayer)
    }
}
