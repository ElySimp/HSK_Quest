package com.faldo.hsk_quest.data.repository

import com.faldo.hsk_quest.data.local.TokenManager
import com.faldo.hsk_quest.data.local.dao.CachedDailyQuestDao
import com.faldo.hsk_quest.data.local.dao.PendingBattleSyncDao
import com.faldo.hsk_quest.data.local.dao.PendingSyncActionDao
import com.faldo.hsk_quest.data.local.entity.CachedDailyQuestEntity
import com.faldo.hsk_quest.data.local.entity.PendingSyncActionEntity
import com.faldo.hsk_quest.data.model.BattleResultRequest
import com.faldo.hsk_quest.data.model.ClaimQuestResponse
import com.faldo.hsk_quest.data.model.DailyQuestItemResponse
import com.faldo.hsk_quest.data.model.DailyQuestListResponse
import com.faldo.hsk_quest.data.remote.ApiErrorParser
import com.faldo.hsk_quest.data.remote.ApiService
import com.faldo.hsk_quest.util.NetworkMonitor
import com.faldo.hsk_quest.util.Resource
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.min

/**
 * Repository for Daily Quests with Room caching, offline battle progress tracking,
 * optimistic offline claims, and server reconciliation.
 */
class QuestRepository(
    private val api: ApiService,
    private val playerRepository: PlayerRepository,
    private val cachedDailyQuestDao: CachedDailyQuestDao? = null,
    private val pendingSyncActionDao: PendingSyncActionDao? = null,
    private val pendingBattleSyncDao: PendingBattleSyncDao? = null,
    private val tokenManager: TokenManager? = null,
    private val networkMonitor: NetworkMonitor? = null,
    private val gson: Gson = Gson(),
) {

    @Volatile
    var cachedDailyQuests: DailyQuestListResponse? = null

    private suspend fun currentUsername(): String = tokenManager?.getUsername() ?: "guest"

    fun clearMemoryCache() {
        cachedDailyQuests = null
    }

    private suspend fun hydrateFromRoomIfNeeded(): DailyQuestListResponse? {
        cachedDailyQuests?.let { return it }
        val entity = cachedDailyQuestDao?.getForUser(currentUsername()) ?: return null
        val parsed = runCatching { gson.fromJson(entity.payloadJson, DailyQuestListResponse::class.java) }.getOrNull()
        cachedDailyQuests = parsed
        return parsed
    }

    private suspend fun persistQuests(quests: DailyQuestListResponse) {
        cachedDailyQuests = quests
        cachedDailyQuestDao?.upsert(
            CachedDailyQuestEntity(
                username = currentUsername(),
                questDate = quests.questDate,
                payloadJson = gson.toJson(quests),
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    private fun recalculateSummary(
        base: DailyQuestListResponse,
        updatedQuests: List<DailyQuestItemResponse>,
        diamondsDelta: Int = 0,
        coinsDelta: Int = 0,
    ): DailyQuestListResponse {
        val completed = updatedQuests.count { it.isCompleted }
        val claimable = updatedQuests.filter { it.canClaim }
        return base.copy(
            completedCount = completed,
            claimableCount = claimable.size,
            claimableDiamonds = claimable.sumOf { it.rewardDiamonds },
            totalDiamonds = (base.totalDiamonds + diamondsDelta).coerceAtLeast(0),
            totalCoins = (base.totalCoins + coinsDelta).coerceAtLeast(0),
            quests = updatedQuests,
        )
    }

    suspend fun getDailyQuests(): Resource<DailyQuestListResponse> = withContext(Dispatchers.IO) {
        val local = hydrateFromRoomIfNeeded()
        val username = currentUsername()
        val hasPendingBattles = pendingBattleSyncDao?.getPendingForUser(username)?.isNotEmpty() == true
        // Avoid overwriting local post-battle quest progress and coins/diamonds while battles await sync.
        if (hasPendingBattles && local != null) {
            return@withContext Resource.Success(local)
        }
        if (networkMonitor?.isOnline() == false) {
            return@withContext if (local != null) {
                Resource.Success(local)
            } else {
                Resource.Error("Connect online once to load today's Daily Quests.")
            }
        }
        try {
            val response = api.getDailyQuests()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                val pendingBattlesAfter = pendingBattleSyncDao?.getPendingForUser(username)?.isNotEmpty() == true
                if (pendingBattlesAfter && local != null) {
                    return@withContext Resource.Success(local)
                }
                val pendingActions = pendingSyncActionDao?.getPendingForUser(username).orEmpty()
                val sameDatePendingClaims = pendingActions.filter {
                    (it.actionType == PendingSyncActionEntity.ACTION_CLAIM_QUEST ||
                        it.actionType == PendingSyncActionEntity.ACTION_CLAIM_ALL_QUESTS) &&
                        (it.payloadJson.isBlank() || it.payloadJson == body.questDate)
                }
                val merged = if (sameDatePendingClaims.isEmpty()) {
                    body
                } else {
                    val claimedKeys = sameDatePendingClaims.flatMap { act ->
                        if (act.actionType == PendingSyncActionEntity.ACTION_CLAIM_ALL_QUESTS) {
                            act.targetKey.split(",").filter { it.isNotBlank() }
                        } else {
                            listOf(act.targetKey)
                        }
                    }.toSet()
                    val patched = body.quests.map { item ->
                        if (item.questKey in claimedKeys && !item.isClaimed) {
                            item.copy(isCompleted = true, isClaimed = true, canClaim = false)
                        } else {
                            item
                        }
                    }
                    recalculateSummary(body, patched)
                }
                persistQuests(merged)
                if (sameDatePendingClaims.isEmpty() && !pendingBattlesAfter) {
                    playerRepository.applyLocalStatsPatch(
                        coins = body.totalCoins,
                        diamonds = body.totalDiamonds,
                    )
                }
                Resource.Success(merged)
            } else if (local != null) {
                Resource.Success(local)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            if (local != null) {
                Resource.Success(local)
            } else {
                Resource.Error(e.message ?: "Failed to load Daily Quests")
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to load Daily Quests")
        }
    }

    /**
     * Applies completed battle deltas to cached daily quests locally so quests can be completed
     * and claimed while offline without modifying server-locked UTC quest_date.
     */
    suspend fun applyLocalBattleProgress(
        request: BattleResultRequest,
        estimatedCoins: Int,
    ) = withContext(Dispatchers.IO) {
        val current = hydrateFromRoomIfNeeded() ?: return@withContext
        val isWin = request.result == "win"
        val isCompleted = request.result == "win" || request.result == "lose"
        val isBossOrEliteWin = isWin && (request.monsterType == "boss" || request.monsterType == "elite")
        val isFlawless = isWin && request.questionsAnswered > 0 && request.correctAnswers >= request.questionsAnswered

        val updatedQuests = current.quests.map { item ->
            val delta = when {
                item.questKey.startsWith("kill_monsters_") -> if (isWin) 1 else 0
                item.questKey.startsWith("boss_hunt_") -> if (isBossOrEliteWin) 1 else 0
                item.questKey.startsWith("arena_runs_") -> if (isCompleted) 1 else 0
                item.questKey.startsWith("flawless_win_") -> if (isFlawless) 1 else 0
                item.questKey.startsWith("deal_damage_") -> request.damageDealt.toInt().coerceAtLeast(0)
                item.questKey.startsWith("correct_ans_") -> request.correctAnswers.coerceAtLeast(0)
                item.questKey.startsWith("practice_q_") -> request.questionsAnswered.coerceAtLeast(0)
                item.questKey.startsWith("earn_coins_") -> if (isWin) estimatedCoins.coerceAtLeast(0) else 0
                else -> 0
            }
            if (delta <= 0) {
                item
            } else {
                val nextProgress = min(item.target, item.progress + delta)
                val completed = item.isCompleted || nextProgress >= item.target
                item.copy(
                    progress = nextProgress,
                    isCompleted = completed,
                    canClaim = completed && !item.isClaimed,
                )
            }
        }
        persistQuests(recalculateSummary(current, updatedQuests))
    }

    private suspend fun claimQuestOptimistically(questKey: String): Resource<ClaimQuestResponse> {
        val current = hydrateFromRoomIfNeeded()
            ?: return Resource.Error("Daily Quests unavailable offline. Connect once first.")
        val target = current.quests.firstOrNull { it.questKey == questKey }
            ?: return Resource.Error("Quest not found")
        if (target.isClaimed) {
            return Resource.Error("Quest reward already claimed.")
        }
        if (!target.isCompleted && target.progress < target.target) {
            return Resource.Error("Quest is not completed yet.")
        }

        val updatedQuests = current.quests.map { item ->
            if (item.questKey == questKey) {
                item.copy(isCompleted = true, isClaimed = true, canClaim = false)
            } else {
                item
            }
        }
        val nextDaily = recalculateSummary(
            base = current,
            updatedQuests = updatedQuests,
            diamondsDelta = target.rewardDiamonds,
            coinsDelta = target.rewardCoins,
        )
        persistQuests(nextDaily)

        val localSnapshot = playerRepository.getLocalPlayerSnapshot()
        val nextCoins = (localSnapshot?.stats?.coins ?: current.totalCoins) + target.rewardCoins
        val nextDiamonds = (localSnapshot?.stats?.diamonds ?: current.totalDiamonds) + target.rewardDiamonds
        playerRepository.applyLocalStatsPatch(coins = nextCoins, diamonds = nextDiamonds)

        pendingSyncActionDao?.insert(
            PendingSyncActionEntity(
                username = currentUsername(),
                actionType = PendingSyncActionEntity.ACTION_CLAIM_QUEST,
                targetKey = questKey,
                payloadJson = current.questDate,
                createdAt = System.currentTimeMillis(),
            )
        )

        return Resource.Success(
            ClaimQuestResponse(
                success = true,
                claimedKeys = listOf(questKey),
                diamondsAwarded = target.rewardDiamonds,
                coinsAwarded = target.rewardCoins,
                totalDiamonds = nextDiamonds,
                totalCoins = nextCoins,
                message = "Claimed offline! Will verify on next sync.",
                daily = nextDaily,
            )
        )
    }

    private suspend fun claimAllQuestsOptimistically(): Resource<ClaimQuestResponse> {
        val current = hydrateFromRoomIfNeeded()
            ?: return Resource.Error("Daily Quests unavailable offline. Connect once first.")
        val claimable = current.quests.filter { !it.isClaimed && (it.isCompleted || it.progress >= it.target) }
        if (claimable.isEmpty()) {
            return Resource.Error("No completed quests available to claim.")
        }
        val claimKeys = claimable.map { it.questKey }
        val diamondsGain = claimable.sumOf { it.rewardDiamonds }
        val coinsGain = claimable.sumOf { it.rewardCoins }

        val updatedQuests = current.quests.map { item ->
            if (item.questKey in claimKeys) {
                item.copy(isCompleted = true, isClaimed = true, canClaim = false)
            } else {
                item
            }
        }
        val nextDaily = recalculateSummary(
            base = current,
            updatedQuests = updatedQuests,
            diamondsDelta = diamondsGain,
            coinsDelta = coinsGain,
        )
        persistQuests(nextDaily)

        val localSnapshot = playerRepository.getLocalPlayerSnapshot()
        val nextCoins = (localSnapshot?.stats?.coins ?: current.totalCoins) + coinsGain
        val nextDiamonds = (localSnapshot?.stats?.diamonds ?: current.totalDiamonds) + diamondsGain
        playerRepository.applyLocalStatsPatch(coins = nextCoins, diamonds = nextDiamonds)

        pendingSyncActionDao?.insert(
            PendingSyncActionEntity(
                username = currentUsername(),
                actionType = PendingSyncActionEntity.ACTION_CLAIM_ALL_QUESTS,
                targetKey = claimKeys.joinToString(","),
                payloadJson = current.questDate,
                createdAt = System.currentTimeMillis(),
            )
        )

        return Resource.Success(
            ClaimQuestResponse(
                success = true,
                claimedKeys = claimKeys,
                diamondsAwarded = diamondsGain,
                coinsAwarded = coinsGain,
                totalDiamonds = nextDiamonds,
                totalCoins = nextCoins,
                message = "Claimed ${claimKeys.size} quest rewards offline! Will verify on next sync.",
                daily = nextDaily,
            )
        )
    }

    suspend fun claimQuest(questKey: String): Resource<ClaimQuestResponse> = withContext(Dispatchers.IO) {
        if (networkMonitor?.isOnline() == false) {
            return@withContext claimQuestOptimistically(questKey)
        }
        try {
            val response = api.claimDailyQuest(questKey)
            val body = response.body()
            if (response.isSuccessful && body != null) {
                persistQuests(body.daily)
                playerRepository.applyLocalStatsPatch(
                    coins = body.totalCoins,
                    diamonds = body.totalDiamonds,
                )
                Resource.Success(body)
            } else if (response.code() >= 500) {
                claimQuestOptimistically(questKey)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            claimQuestOptimistically(questKey)
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to claim quest reward")
        }
    }

    suspend fun claimAllQuests(): Resource<ClaimQuestResponse> = withContext(Dispatchers.IO) {
        if (networkMonitor?.isOnline() == false) {
            return@withContext claimAllQuestsOptimistically()
        }
        try {
            val response = api.claimAllDailyQuests()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                persistQuests(body.daily)
                playerRepository.applyLocalStatsPatch(
                    coins = body.totalCoins,
                    diamonds = body.totalDiamonds,
                )
                Resource.Success(body)
            } else if (response.code() >= 500) {
                claimAllQuestsOptimistically()
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            claimAllQuestsOptimistically()
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to claim quest rewards")
        }
    }

    suspend fun syncClaimQuestDirect(questKey: String): ActionSyncOutcome = withContext(Dispatchers.IO) {
        try {
            val response = api.claimDailyQuest(questKey)
            val body = response.body()
            when {
                response.isSuccessful && body != null -> {
                    persistQuests(body.daily)
                    playerRepository.applyLocalStatsPatch(
                        coins = body.totalCoins,
                        diamonds = body.totalDiamonds,
                    )
                    ActionSyncOutcome.Synced
                }
                response.code() == 401 -> ActionSyncOutcome.Unauthorized
                response.code() in listOf(400, 404, 409, 422) ->
                    ActionSyncOutcome.RejectedPermanent(response.code(), ApiErrorParser.parse(response))
                else -> ActionSyncOutcome.TransientFailure(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            ActionSyncOutcome.TransientFailure(AuthRepository.NETWORK_ERROR)
        } catch (e: Exception) {
            ActionSyncOutcome.TransientFailure(e.message ?: "Failed to sync quest claim")
        }
    }

    suspend fun syncClaimAllQuestsDirect(): ActionSyncOutcome = withContext(Dispatchers.IO) {
        try {
            val response = api.claimAllDailyQuests()
            val body = response.body()
            when {
                response.isSuccessful && body != null -> {
                    persistQuests(body.daily)
                    playerRepository.applyLocalStatsPatch(
                        coins = body.totalCoins,
                        diamonds = body.totalDiamonds,
                    )
                    ActionSyncOutcome.Synced
                }
                response.code() == 401 -> ActionSyncOutcome.Unauthorized
                response.code() in listOf(400, 404, 409, 422) ->
                    ActionSyncOutcome.RejectedPermanent(response.code(), ApiErrorParser.parse(response))
                else -> ActionSyncOutcome.TransientFailure(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            ActionSyncOutcome.TransientFailure(AuthRepository.NETWORK_ERROR)
        } catch (e: Exception) {
            ActionSyncOutcome.TransientFailure(e.message ?: "Failed to sync quest rewards")
        }
    }

    suspend fun refreshAuthoritativeQuests(): Resource<DailyQuestListResponse> = withContext(Dispatchers.IO) {
        try {
            val response = api.getDailyQuests()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                persistQuests(body)
                playerRepository.applyLocalStatsPatch(
                    coins = body.totalCoins,
                    diamonds = body.totalDiamonds,
                )
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to refresh quests")
        }
    }
}
