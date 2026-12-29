package com.faldo.hsk_quest.data.repository

import com.faldo.hsk_quest.data.local.TokenManager
import com.faldo.hsk_quest.data.local.dao.AppNotificationDao
import com.faldo.hsk_quest.data.local.dao.PendingBattleSyncDao
import com.faldo.hsk_quest.data.local.dao.PendingSyncActionDao
import com.faldo.hsk_quest.data.local.entity.AppNotificationEntity
import com.faldo.hsk_quest.data.local.entity.PendingBattleSyncEntity
import com.faldo.hsk_quest.data.local.entity.PendingSyncActionEntity
import com.faldo.hsk_quest.data.model.BattleResultRequest
import com.faldo.hsk_quest.data.model.BattleResultResponse
import com.faldo.hsk_quest.data.repository.BattleRepository.BattleSubmitOutcome
import com.faldo.hsk_quest.data.repository.BattleRepository.OptimisticBattleOutcome
import com.faldo.hsk_quest.util.NetworkMonitor
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Coordinates local-first optimistic saving for battles, pet equipment, and quest claims,
 * sequential background verification on reconnect, and rollback notifications on rejection.
 */
class BattleSyncManager(
    private val outboxStore: OutboxStore,
    private val notificationStore: NotificationStore,
    private val syncGateway: SyncGateway,
    private val actionOutboxStore: ActionOutboxStore? = null,
    private val backgroundScope: CoroutineScope? = null,
    private val gson: Gson = Gson(),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    data class CloudSyncResult(
        val success: Boolean,
        val syncedCount: Int,
        val rejectedCount: Int,
        val remainingPending: Int,
        val message: String,
    )

    constructor(
        pendingBattleSyncDao: PendingBattleSyncDao,
        appNotificationDao: AppNotificationDao,
        battleRepository: BattleRepository,
        playerRepository: PlayerRepository,
        petRepository: PetRepository,
        tokenManager: TokenManager,
        networkMonitor: NetworkMonitor,
        pendingSyncActionDao: PendingSyncActionDao? = null,
        questRepository: QuestRepository? = null,
        backgroundScope: CoroutineScope? = null,
    ) : this(
        outboxStore = object : OutboxStore {
            override suspend fun upsert(entry: PendingBattleSyncEntity) =
                pendingBattleSyncDao.upsert(entry)

            override suspend fun getPendingForUser(username: String) =
                pendingBattleSyncDao.getPendingForUser(username)

            override fun observePendingCount(username: String): Flow<Int> =
                pendingBattleSyncDao.observePendingCount(username)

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
            ) {
                battleRepository.applyOptimisticLocalRewards(
                    username = username,
                    request = request,
                    estimatedXp = estimatedXp,
                    estimatedCoins = estimatedCoins,
                    survivalHp = survivalHp,
                )
            }

            override suspend fun applyOptimisticLocalRewardsWithOutcome(
                username: String,
                request: BattleResultRequest,
                estimatedXp: Int,
                estimatedCoins: Int,
                survivalHp: Int,
            ): OptimisticBattleOutcome? = battleRepository.applyOptimisticLocalRewardsWithOutcome(
                username = username,
                request = request,
                estimatedXp = estimatedXp,
                estimatedCoins = estimatedCoins,
                survivalHp = survivalHp,
            )

            override suspend fun applyLocalQuestBattleProgress(
                request: BattleResultRequest,
                estimatedCoins: Int,
            ) {
                questRepository?.applyLocalBattleProgress(request, estimatedCoins)
            }

            override suspend fun refreshAuthoritativeProfile() {
                playerRepository.fetchProfile()
            }

            override suspend fun refreshAuthoritativePets() {
                petRepository.getPets()
            }

            override suspend fun refreshAuthoritativeQuests() {
                questRepository?.refreshAuthoritativeQuests()
            }

            override fun updateLocalPetAffection(affection: Float?) {
                affection?.let { petRepository.updateActivePetAffectionLocal(it) }
            }

            override suspend fun saveLocalPetAffection(affection: Float?) {
                affection?.let { petRepository.saveActivePetAffectionLocal(it) }
            }

            override suspend fun syncEquipPet(petId: Int): ActionSyncOutcome =
                petRepository.syncEquipPetDirect(petId)

            override suspend fun syncClaimQuest(questKey: String): ActionSyncOutcome =
                questRepository?.syncClaimQuestDirect(questKey) ?: ActionSyncOutcome.Synced

            override suspend fun syncClaimAllQuests(): ActionSyncOutcome =
                questRepository?.syncClaimAllQuestsDirect() ?: ActionSyncOutcome.Synced
        },
        actionOutboxStore = pendingSyncActionDao?.let { dao ->
            object : ActionOutboxStore {
                override suspend fun getPendingForUser(username: String): List<PendingSyncActionEntity> =
                    dao.getPendingForUser(username)

                override fun observePendingCount(username: String): Flow<Int> =
                    dao.observePendingCount(username)

                override suspend fun deleteById(id: Long) = dao.deleteById(id)

                override suspend fun markRetryFailure(id: Long, error: String?) =
                    dao.markRetryFailure(id, error)
            }
        },
        backgroundScope = backgroundScope,
    )

    interface OutboxStore {
        suspend fun upsert(entry: PendingBattleSyncEntity)
        suspend fun getPendingForUser(username: String): List<PendingBattleSyncEntity>
        fun observePendingCount(username: String): Flow<Int> = flowOf(0)
        suspend fun deleteById(clientBattleId: String)
        suspend fun markRetryFailure(clientBattleId: String, error: String?)
    }

    interface ActionOutboxStore {
        suspend fun getPendingForUser(username: String): List<PendingSyncActionEntity>
        fun observePendingCount(username: String): Flow<Int>
        suspend fun deleteById(id: Long)
        suspend fun markRetryFailure(id: Long, error: String?)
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
        suspend fun applyOptimisticLocalRewardsWithOutcome(
            username: String,
            request: BattleResultRequest,
            estimatedXp: Int,
            estimatedCoins: Int,
            survivalHp: Int,
        ): OptimisticBattleOutcome? {
            applyOptimisticLocalRewards(username, request, estimatedXp, estimatedCoins, survivalHp)
            return null
        }
        suspend fun applyLocalQuestBattleProgress(
            request: BattleResultRequest,
            estimatedCoins: Int,
        ) {}
        suspend fun refreshAuthoritativeProfile()
        suspend fun refreshAuthoritativePets() {}
        suspend fun refreshAuthoritativeQuests() {}
        fun updateLocalPetAffection(affection: Float?)
        suspend fun saveLocalPetAffection(affection: Float?) {
            updateLocalPetAffection(affection)
        }
        suspend fun syncEquipPet(petId: Int): ActionSyncOutcome = ActionSyncOutcome.Synced
        suspend fun syncClaimQuest(questKey: String): ActionSyncOutcome = ActionSyncOutcome.Synced
        suspend fun syncClaimAllQuests(): ActionSyncOutcome = ActionSyncOutcome.Synced
    }

    private val syncMutex = Mutex()
    private val freshOnlineBattleIds = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var autoSyncStarted = false

    fun observeTotalPendingCount(username: String): Flow<Int> {
        val actionFlow = actionOutboxStore?.observePendingCount(username) ?: flowOf(0)
        return combine(outboxStore.observePendingCount(username), actionFlow) { battles, actions ->
            battles + actions
        }
    }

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
     * Persists the battle payload to the local outbox immediately, updates local stats/quests
     * optimistically when using instant local-first save, and triggers background sync when online.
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
                recordPendingNotification = true,
            )
        }

        if (backgroundScope != null) {
            val instant = saveOptimisticallyWhenUnavailable(
                username = username,
                request = normalizedRequest,
                monsterLabel = monsterLabel,
                estimatedXp = estimatedXp,
                estimatedCoins = estimatedCoins,
                survivalHp = survivalHp,
                reason = "Verifying battle in background.",
                recordPendingNotification = false,
            )
            freshOnlineBattleIds.add(clientId)
            backgroundScope.launch {
                flushPendingQueue(usernameOverride = username)
            }
            return instant
        }

        return syncMutex.withLock {
            when (val outcome = syncGateway.submitBattleResult(normalizedRequest, applyCacheUpdate = true)) {
                is BattleSubmitOutcome.Verified -> {
                    outboxStore.deleteById(clientId)
                    syncGateway.saveLocalPetAffection(outcome.response.petAffection?.toFloat())
                    syncGateway.applyLocalQuestBattleProgress(normalizedRequest, estimatedCoins)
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
                        recordPendingNotification = true,
                    )
                }
            }
        }
    }

    /**
     * Triggers an immediate sequential cloud sync and authoritative refresh.
     */
    suspend fun syncAllNow(usernameOverride: String? = null): CloudSyncResult {
        if (!syncGateway.isOnline()) {
            val username = usernameOverride ?: syncGateway.currentUsername()
            val remaining = outboxStore.getPendingForUser(username).size +
                (actionOutboxStore?.getPendingForUser(username)?.size ?: 0)
            return CloudSyncResult(
                success = false,
                syncedCount = 0,
                rejectedCount = 0,
                remainingPending = remaining,
                message = "Device offline — $remaining change(s) queued locally.",
            )
        }
        return flushPendingQueue(usernameOverride = usernameOverride, forceRefreshWhenEmpty = true)
    }

    /**
     * Drains pending battles first and pending pet/quest mutations second in chronological order.
     */
    suspend fun flushPendingQueue(
        usernameOverride: String? = null,
        forceRefreshWhenEmpty: Boolean = false,
    ): CloudSyncResult {
        if (!syncGateway.isOnline()) {
            return CloudSyncResult(
                success = false,
                syncedCount = 0,
                rejectedCount = 0,
                remainingPending = 0,
                message = "Offline",
            )
        }
        val username = usernameOverride ?: syncGateway.currentUsername()
        return syncMutex.withLock {
            var syncedCount = 0
            var rejectedCount = 0
            var haltedOnError = false

            // Phase 1: Drain battle outbox before quest/pet actions so server quest counters catch up.
            val pendingBattles = outboxStore.getPendingForUser(username)
            for (item in pendingBattles) {
                val request = runCatching {
                    gson.fromJson(item.payloadJson, BattleResultRequest::class.java)
                }.getOrNull()
                if (request == null) {
                    outboxStore.deleteById(item.clientBattleId)
                    continue
                }

                when (val outcome = syncGateway.submitBattleResult(request, applyCacheUpdate = false)) {
                    is BattleSubmitOutcome.Verified -> {
                        val wasFreshOnline = freshOnlineBattleIds.remove(item.clientBattleId)
                        outboxStore.deleteById(item.clientBattleId)
                        syncedCount += 1
                        syncGateway.saveLocalPetAffection(outcome.response.petAffection?.toFloat())
                        // Skip unread "Battle Synced" notifications for normal online battles; keep them for deferred/retried syncs.
                        if (!wasFreshOnline || item.retryCount > 0) {
                            notificationStore.insert(
                                AppNotificationEntity(
                                    username = username,
                                    type = TYPE_SYNC_OK,
                                    title = "Battle Synced",
                                    message = "${item.monsterLabel} verified! +${outcome.response.xpEarned} XP, +${outcome.response.coinsEarned} Coins confirmed.",
                                    xpDelta = outcome.response.xpEarned,
                                    coinsDelta = outcome.response.coinsEarned,
                                    isRead = false,
                                    createdAt = clock(),
                                )
                            )
                        }
                    }
                    is BattleSubmitOutcome.RejectedInvalid -> {
                        freshOnlineBattleIds.remove(item.clientBattleId)
                        outboxStore.deleteById(item.clientBattleId)
                        rejectedCount += 1
                        notificationStore.insert(
                            AppNotificationEntity(
                                username = username,
                                type = TYPE_SESSION_INVALIDATED,
                                title = "Offline Battle Invalidated",
                                message = "${item.monsterLabel} failed verification (${outcome.reason}). ${item.estimatedXp} XP and ${item.estimatedCoins} Coins were rolled back.",
                                xpDelta = -item.estimatedXp,
                                coinsDelta = -item.estimatedCoins,
                                isRead = false,
                                createdAt = clock(),
                            )
                        )
                    }
                    BattleSubmitOutcome.Unauthorized -> {
                        freshOnlineBattleIds.remove(item.clientBattleId)
                        haltedOnError = true
                        break
                    }
                    is BattleSubmitOutcome.TransientFailure -> {
                        freshOnlineBattleIds.remove(item.clientBattleId)
                        outboxStore.markRetryFailure(item.clientBattleId, outcome.reason)
                        haltedOnError = true
                        break
                    }
                }
            }

            // Phase 2: Drain non-battle queued actions only after battles flushed cleanly.
            if (!haltedOnError && actionOutboxStore != null) {
                val pendingActions = actionOutboxStore.getPendingForUser(username)
                for (action in pendingActions) {
                    val outcome = when (action.actionType) {
                        PendingSyncActionEntity.ACTION_EQUIP_PET -> {
                            val petId = action.targetKey.toIntOrNull()
                            if (petId == null) {
                                actionOutboxStore.deleteById(action.id)
                                continue
                            }
                            syncGateway.syncEquipPet(petId)
                        }
                        PendingSyncActionEntity.ACTION_CLAIM_QUEST ->
                            syncGateway.syncClaimQuest(action.targetKey)
                        PendingSyncActionEntity.ACTION_CLAIM_ALL_QUESTS ->
                            syncGateway.syncClaimAllQuests()
                        else -> {
                            actionOutboxStore.deleteById(action.id)
                            continue
                        }
                    }

                    when (outcome) {
                        ActionSyncOutcome.Synced -> {
                            actionOutboxStore.deleteById(action.id)
                            syncedCount += 1
                        }
                        is ActionSyncOutcome.RejectedPermanent -> {
                            actionOutboxStore.deleteById(action.id)
                            rejectedCount += 1
                            notificationStore.insert(
                                AppNotificationEntity(
                                    username = username,
                                    type = TYPE_SESSION_INVALIDATED,
                                    title = "Offline Action Rolled Back",
                                    message = "Action ${action.actionType} could not be verified (${outcome.reason}). Local state synced to cloud.",
                                    xpDelta = 0,
                                    coinsDelta = 0,
                                    isRead = false,
                                    createdAt = clock(),
                                )
                            )
                        }
                        ActionSyncOutcome.Unauthorized -> {
                            haltedOnError = true
                            break
                        }
                        is ActionSyncOutcome.TransientFailure -> {
                            actionOutboxStore.markRetryFailure(action.id, outcome.reason)
                            haltedOnError = true
                            break
                        }
                    }
                }
            }

            val remaining = outboxStore.getPendingForUser(username).size +
                (actionOutboxStore?.getPendingForUser(username)?.size ?: 0)

            // Phase 3: Only reconcile authoritative server state once outbox is completely drained
            // so partial syncs never roll back remaining local battles or actions.
            if (remaining == 0 && (syncedCount > 0 || rejectedCount > 0 || forceRefreshWhenEmpty)) {
                runCatching { syncGateway.refreshAuthoritativeProfile() }
                runCatching { syncGateway.refreshAuthoritativePets() }
                runCatching { syncGateway.refreshAuthoritativeQuests() }
            }

            val msg = when {
                haltedOnError -> "Partial sync ($syncedCount synced, $remaining remaining)."
                rejectedCount > 0 -> "Synced $syncedCount item(s); $rejectedCount rolled back by server."
                syncedCount > 0 -> "Cloud synced ($syncedCount change(s) verified)."
                else -> "Cloud already up to date."
            }
            CloudSyncResult(
                success = !haltedOnError,
                syncedCount = syncedCount,
                rejectedCount = rejectedCount,
                remainingPending = remaining,
                message = msg,
            )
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
        recordPendingNotification: Boolean,
    ): BattleResultResponse {
        val optimistic = syncGateway.applyOptimisticLocalRewardsWithOutcome(
            username = username,
            request = request,
            estimatedXp = estimatedXp,
            estimatedCoins = estimatedCoins,
            survivalHp = survivalHp,
        )
        syncGateway.applyLocalQuestBattleProgress(request, estimatedCoins)
        if (recordPendingNotification) {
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
        }
        return BattleResultResponse(
            result = request.result,
            xpEarned = estimatedXp,
            coinsEarned = estimatedCoins,
            damageDealt = request.damageDealt,
            levelUp = optimistic?.levelUp ?: false,
            newLevel = optimistic?.newLevel,
            statPointsAvailable = optimistic?.statPointsAvailable ?: 0,
            survivalHp = survivalHp,
            lostItem = null,
            message = when (request.result) {
                "win" -> "Victory saved locally!"
                "flee" -> "Tactical retreat saved locally."
                else -> "Defeat saved locally."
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
