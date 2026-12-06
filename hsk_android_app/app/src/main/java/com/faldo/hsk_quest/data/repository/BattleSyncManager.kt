package com.faldo.hsk_quest.data.repository

import com.faldo.hsk_quest.data.local.TokenManager
import com.faldo.hsk_quest.data.local.dao.AppNotificationDao
import com.faldo.hsk_quest.data.local.dao.PendingBattleSyncDao
import com.faldo.hsk_quest.data.local.entity.AppNotificationEntity
import com.faldo.hsk_quest.data.local.entity.PendingBattleSyncEntity
import com.faldo.hsk_quest.data.model.BattleResultRequest
import com.faldo.hsk_quest.data.model.BattleResultResponse
import com.faldo.hsk_quest.data.repository.BattleRepository.BattleSubmitOutcome
import com.faldo.hsk_quest.util.NetworkMonitor
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Coordinates local-first optimistic battle saving, queued background verification
 * on reconnect, and rollback notifications when the backend invalidates a session.
 */
class BattleSyncManager(
    private val outboxStore: OutboxStore,
    private val notificationStore: NotificationStore,
    private val syncGateway: SyncGateway,
    private val gson: Gson = Gson(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    constructor(
        pendingBattleSyncDao: PendingBattleSyncDao,
        appNotificationDao: AppNotificationDao,
        battleRepository: BattleRepository,
        playerRepository: PlayerRepository,
        petRepository: PetRepository,
        tokenManager: TokenManager,
        networkMonitor: NetworkMonitor,
    ) : this(
        outboxStore = object : OutboxStore {
            override suspend fun upsert(entry: PendingBattleSyncEntity) =
                pendingBattleSyncDao.upsert(entry)

            override suspend fun getPendingForUser(username: String) =
                pendingBattleSyncDao.getPendingForUser(username)

            override suspend fun deleteById(clientBattleId: String) =
                pendingBattleSyncDao.deleteById(clientBattleId)

            override suspend fun markRetryFailure(clientBattleId: String, error: String?) =
                pendingBattleSyncDao.markRetryFailure(clientBattleId, error)
        },
        notificationStore = object : NotificationStore {
            override suspend fun insert(notification: AppNotificationEntity): Long =
                appNotificationDao.insert(notification)

            override fun observeForUser(username: String): Flow<List<AppNotificationEntity>> =
                appNotificationDao.observeForUser(username)

            override fun observeUnreadCount(username: String): Flow<Int> =
                appNotificationDao.observeUnreadCount(username)

            override suspend fun markAllRead(username: String) =
                appNotificationDao.markAllRead(username)

            override suspend fun clearForUser(username: String) =
                appNotificationDao.clearForUser(username)
        },
        syncGateway = object : SyncGateway {
            override suspend fun currentUsername(): String = tokenManager.getUsername() ?: "guest"

            override fun isOnline(): Boolean = networkMonitor.isOnline()

            override val isOnlineFlow: StateFlow<Boolean> = networkMonitor.isOnlineFlow

            override suspend fun submitBattleResult(
                request: BattleResultRequest,
                applyCacheUpdate: Boolean,
            ): BattleSubmitOutcome = battleRepository.submitBattleResultStructured(request, applyCacheUpdate)

            override suspend fun applyOptimisticLocalRewards(
                username: String,
                request: BattleResultRequest,
                estimatedXp: Int,
                estimatedCoins: Int,
                survivalHp: Int,
            ) = battleRepository.applyOptimisticLocalRewards(
                username = username,
                request = request,
                estimatedXp = estimatedXp,
                estimatedCoins = estimatedCoins,
                survivalHp = survivalHp,
            )

            override suspend fun refreshAuthoritativeProfile() {
                playerRepository.fetchProfile()
            }

            override fun updateLocalPetAffection(affection: Float?) {
                affection?.let { petRepository.updateActivePetAffectionLocal(it) }
            }
        },
    )

    interface OutboxStore {
        suspend fun upsert(entry: PendingBattleSyncEntity)
        suspend fun getPendingForUser(username: String): List<PendingBattleSyncEntity>
        suspend fun deleteById(clientBattleId: String)
        suspend fun markRetryFailure(clientBattleId: String, error: String?)
    }

    interface NotificationStore {
        suspend fun insert(notification: AppNotificationEntity): Long
        fun observeForUser(username: String): Flow<List<AppNotificationEntity>>
        fun observeUnreadCount(username: String): Flow<Int>
        suspend fun markAllRead(username: String)
        suspend fun clearForUser(username: String)
    }

    interface SyncGateway {
        suspend fun currentUsername(): String
        fun isOnline(): Boolean
        val isOnlineFlow: StateFlow<Boolean>
        suspend fun submitBattleResult(
            request: BattleResultRequest,
            applyCacheUpdate: Boolean,
        ): BattleSubmitOutcome
        suspend fun applyOptimisticLocalRewards(
            username: String,
            request: BattleResultRequest,
            estimatedXp: Int,
            estimatedCoins: Int,
            survivalHp: Int,
        )
        suspend fun refreshAuthoritativeProfile()
        fun updateLocalPetAffection(affection: Float?)
    }

    private val syncMutex = Mutex()
    @Volatile
    private var autoSyncStarted = false

    fun startAutoSync(scope: CoroutineScope) {
        if (autoSyncStarted) return
        autoSyncStarted = true
        scope.launch {
            syncGateway.isOnlineFlow
                .filter { it }
                .collect {
                    flushPendingQueue()
                }
        }
    }

    /**
     * Persists the battle payload to the local outbox first, tries immediate server sync
     * when online, and returns a UI-ready [BattleResultResponse] (verified, optimistic offline,
     * or invalidated with authoritative rollback).
     */
    suspend fun enqueueAndTrySync(
        request: BattleResultRequest,
        monsterLabel: String,
        estimatedXp: Int,
        estimatedCoins: Int,
        survivalHp: Int,
    ): BattleResultResponse {
        val username = syncGateway.currentUsername()
        val clientId = request.clientBattleId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val normalizedRequest = request.copy(clientBattleId = clientId)
        val outboxEntry = PendingBattleSyncEntity(
            clientBattleId = clientId,
            username = username,
            payloadJson = gson.toJson(normalizedRequest),
            monsterLabel = monsterLabel,
            estimatedXp = estimatedXp,
            estimatedCoins = estimatedCoins,
            createdAt = clock(),
        )
        outboxStore.upsert(outboxEntry)

        if (!syncGateway.isOnline()) {
            return saveOptimisticallyWhenUnavailable(
                username = username,
                request = normalizedRequest,
                monsterLabel = monsterLabel,
                estimatedXp = estimatedXp,
                estimatedCoins = estimatedCoins,
                survivalHp = survivalHp,
                reason = "Device offline during battle completion.",
            )
        }

        return syncMutex.withLock {
            when (val outcome = syncGateway.submitBattleResult(normalizedRequest, applyCacheUpdate = true)) {
                is BattleSubmitOutcome.Verified -> {
                    outboxStore.deleteById(clientId)
                    syncGateway.updateLocalPetAffection(outcome.response.petAffection?.toFloat())
                    outcome.response
                }
                is BattleSubmitOutcome.RejectedInvalid -> {
                    outboxStore.deleteById(clientId)
                    syncGateway.refreshAuthoritativeProfile()
                    notificationStore.insert(
                        AppNotificationEntity(
                            username = username,
                            type = TYPE_SESSION_INVALIDATED,
                            title = "Battle Session Invalidated",
                            message = "$monsterLabel could not be verified: ${outcome.reason}. Pending rewards were rolled back.",
                            xpDelta = -estimatedXp,
                            coinsDelta = -estimatedCoins,
                            isRead = false,
                            createdAt = clock(),
                        )
                    )
                    BattleResultResponse(
                        result = normalizedRequest.result,
                        xpEarned = 0,
                        coinsEarned = 0,
                        damageDealt = normalizedRequest.damageDealt,
                        levelUp = false,
                        newLevel = null,
                        statPointsAvailable = 0,
                        survivalHp = survivalHp,
                        lostItem = null,
                        message = "Session rejected by server: ${outcome.reason}",
                    )
                }
                BattleSubmitOutcome.Unauthorized -> {
                    // Keep entry in outbox; AuthInterceptor already triggered re-login redirect.
                    BattleResultResponse(
                        result = normalizedRequest.result,
                        xpEarned = 0,
                        coinsEarned = 0,
                        damageDealt = normalizedRequest.damageDealt,
                        levelUp = false,
                        newLevel = null,
                        statPointsAvailable = 0,
                        survivalHp = survivalHp,
                        lostItem = null,
                        message = "Session expired before sync completed. Log in again to sync.",
                    )
                }
                is BattleSubmitOutcome.TransientFailure -> {
                    outboxStore.markRetryFailure(clientId, outcome.reason)
                    saveOptimisticallyWhenUnavailable(
                        username = username,
                        request = normalizedRequest,
                        monsterLabel = monsterLabel,
                        estimatedXp = estimatedXp,
                        estimatedCoins = estimatedCoins,
                        survivalHp = survivalHp,
                        reason = outcome.reason,
                    )
                }
            }
        }
    }

    /**
     * Drains all pending outbox items for the current (or specified) user in chronological order.
     */
    suspend fun flushPendingQueue(usernameOverride: String? = null) {
        if (!syncGateway.isOnline()) return
        val username = usernameOverride ?: syncGateway.currentUsername()
        syncMutex.withLock {
            val pendingItems = outboxStore.getPendingForUser(username)
            for (item in pendingItems) {
                val request = runCatching {
                    gson.fromJson(item.payloadJson, BattleResultRequest::class.java)
                }.getOrNull()
                if (request == null) {
                    outboxStore.deleteById(item.clientBattleId)
                    continue
                }

                when (val outcome = syncGateway.submitBattleResult(request, applyCacheUpdate = false)) {
                    is BattleSubmitOutcome.Verified -> {
                        outboxStore.deleteById(item.clientBattleId)
                        syncGateway.refreshAuthoritativeProfile()
                        syncGateway.updateLocalPetAffection(outcome.response.petAffection?.toFloat())
                        notificationStore.insert(
                            AppNotificationEntity(
                                username = username,
                                type = TYPE_SYNC_OK,
                                title = "Offline Battle Verified",
                                message = "${item.monsterLabel} synced! +${outcome.response.xpEarned} XP, +${outcome.response.coinsEarned} Coins confirmed.",
                                xpDelta = outcome.response.xpEarned,
                                coinsDelta = outcome.response.coinsEarned,
                                isRead = false,
                                createdAt = clock(),
                            )
                        )
                    }
                    is BattleSubmitOutcome.RejectedInvalid -> {
                        outboxStore.deleteById(item.clientBattleId)
                        syncGateway.refreshAuthoritativeProfile()
                        notificationStore.insert(
                            AppNotificationEntity(
                                username = username,
                                type = TYPE_SESSION_INVALIDATED,
                                title = "Offline Battle Invalidated",
                                message = "${item.monsterLabel} failed verification (${outcome.reason}). ${item.estimatedXp} XP and ${item.estimatedCoins} Coins were forfeited.",
                                xpDelta = -item.estimatedXp,
                                coinsDelta = -item.estimatedCoins,
                                isRead = false,
                                createdAt = clock(),
                            )
                        )
                    }
                    BattleSubmitOutcome.Unauthorized -> {
                        // Leave queued until user re-authenticates.
                        break
                    }
                    is BattleSubmitOutcome.TransientFailure -> {
                        outboxStore.markRetryFailure(item.clientBattleId, outcome.reason)
                        break
                    }
                }
            }
        }
    }

    private suspend fun saveOptimisticallyWhenUnavailable(
        username: String,
        request: BattleResultRequest,
        monsterLabel: String,
        estimatedXp: Int,
        estimatedCoins: Int,
        survivalHp: Int,
        reason: String,
    ): BattleResultResponse {
        syncGateway.applyOptimisticLocalRewards(
            username = username,
            request = request,
            estimatedXp = estimatedXp,
            estimatedCoins = estimatedCoins,
            survivalHp = survivalHp,
        )
        notificationStore.insert(
            AppNotificationEntity(
                username = username,
                type = TYPE_SYNC_PENDING,
                title = "Battle Queued for Sync",
                message = "$monsterLabel saved locally ($reason). Will auto-verify once online.",
                xpDelta = estimatedXp,
                coinsDelta = estimatedCoins,
                isRead = false,
                createdAt = clock(),
            )
        )
        return BattleResultResponse(
            result = request.result,
            xpEarned = estimatedXp,
            coinsEarned = estimatedCoins,
            damageDealt = request.damageDealt,
            levelUp = false,
            newLevel = null,
            statPointsAvailable = 0,
            survivalHp = survivalHp,
            lostItem = null,
            message = when (request.result) {
                "win" -> "Saved offline! Pending background verification."
                "flee" -> "Tactical retreat saved offline."
                else -> "Defeat saved offline."
            },
        )
    }

    companion object {
        const val TYPE_SESSION_INVALIDATED = "SESSION_INVALIDATED"
        const val TYPE_SYNC_OK = "SYNC_OK"
        const val TYPE_SYNC_PENDING = "SYNC_PENDING"
        const val TYPE_INFO = "INFO"
    }
}
