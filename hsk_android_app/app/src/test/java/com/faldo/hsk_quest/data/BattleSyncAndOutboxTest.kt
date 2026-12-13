package com.faldo.hsk_quest.data

import com.faldo.hsk_quest.data.local.EngineSettingsManager
import com.faldo.hsk_quest.data.local.entity.AppNotificationEntity
import com.faldo.hsk_quest.data.local.entity.PendingBattleSyncEntity
import com.faldo.hsk_quest.data.local.entity.PendingSyncActionEntity
import com.faldo.hsk_quest.data.model.BattleResultRequest
import com.faldo.hsk_quest.data.model.BattleResultResponse
import com.faldo.hsk_quest.data.repository.ActionSyncOutcome
import com.faldo.hsk_quest.data.repository.BattleRepository.BattleSubmitOutcome
import com.faldo.hsk_quest.data.repository.BattleRepository.OptimisticBattleOutcome
import com.faldo.hsk_quest.data.repository.BattleSyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BattleSyncAndOutboxTest {

    private class FakeOutboxStore : BattleSyncManager.OutboxStore {
        val entries = linkedMapOf<String, PendingBattleSyncEntity>()

        override suspend fun upsert(entry: PendingBattleSyncEntity) {
            entries[entry.clientBattleId] = entry
        }

        override fun observePendingCount(username: String): Flow<Int> =
            MutableStateFlow(entries.values.count { it.username == username })

        override suspend fun getPendingForUser(username: String): List<PendingBattleSyncEntity> =
            entries.values.filter { it.username == username }.sortedBy { it.createdAt }

        override suspend fun deleteById(clientBattleId: String) {
            entries.remove(clientBattleId)
        }

        override suspend fun markRetryFailure(clientBattleId: String, error: String?) {
            entries[clientBattleId]?.let { existing ->
                entries[clientBattleId] = existing.copy(
                    retryCount = existing.retryCount + 1,
                    lastError = error,
                )
            }
        }
    }

    private class FakeNotificationStore : BattleSyncManager.NotificationStore {
        private var nextId = 1L
        private val items = MutableStateFlow<List<AppNotificationEntity>>(emptyList())

        val snapshot: List<AppNotificationEntity> get() = items.value

        override suspend fun insert(notification: AppNotificationEntity): Long {
            val id = nextId++
            items.value = listOf(notification.copy(id = id)) + items.value
            return id
        }

        override fun observeForUser(username: String): Flow<List<AppNotificationEntity>> =
            items.map { list -> list.filter { it.username == username } }

        override fun observeUnreadCount(username: String): Flow<Int> =
            items.map { list -> list.count { it.username == username && !it.isRead } }

        override suspend fun markAllRead(username: String) {
            items.value = items.value.map { if (it.username == username) it.copy(isRead = true) else it }
        }

        override suspend fun clearForUser(username: String) {
            items.value = items.value.filterNot { it.username == username }
        }
    }

    private class FakeSyncGateway(
        var online: Boolean,
        var handler: (BattleResultRequest) -> BattleSubmitOutcome,
    ) : BattleSyncManager.SyncGateway {
        private val _onlineFlow = MutableStateFlow(online)
        var optimisticCalls = 0
        var rollbackRefreshes = 0
        var questProgressCalls = 0
        var updatedAffection: Float? = null
        val callSequence = mutableListOf<String>()
        var nextOptimisticOutcome: OptimisticBattleOutcome? = null
        var equipHandler: (Int) -> ActionSyncOutcome = { ActionSyncOutcome.Synced }
        var claimQuestHandler: (String) -> ActionSyncOutcome = { ActionSyncOutcome.Synced }

        override suspend fun currentUsername(): String = "tester"
        override fun isOnline(): Boolean = online
        override val isOnlineFlow: StateFlow<Boolean> = _onlineFlow

        override suspend fun submitBattleResult(
            request: BattleResultRequest,
            applyCacheUpdate: Boolean,
        ): BattleSubmitOutcome {
            callSequence.add("battle:${request.clientBattleId}")
            return handler(request)
        }

        override suspend fun applyOptimisticLocalRewards(
            username: String,
            request: BattleResultRequest,
            estimatedXp: Int,
            estimatedCoins: Int,
            survivalHp: Int,
        ) {
            optimisticCalls++
        }

        override suspend fun applyOptimisticLocalRewardsWithOutcome(
            username: String,
            request: BattleResultRequest,
            estimatedXp: Int,
            estimatedCoins: Int,
            survivalHp: Int,
        ): OptimisticBattleOutcome? {
            optimisticCalls++
            return nextOptimisticOutcome
        }

        override suspend fun applyLocalQuestBattleProgress(
            request: BattleResultRequest,
            estimatedCoins: Int,
        ) {
            questProgressCalls++
        }

        override suspend fun syncEquipPet(petId: Int): ActionSyncOutcome {
            callSequence.add("equip:$petId")
            return equipHandler(petId)
        }

        override suspend fun syncClaimQuest(questKey: String): ActionSyncOutcome {
            callSequence.add("claim:$questKey")
            return claimQuestHandler(questKey)
        }

        override suspend fun refreshAuthoritativeProfile() {
            rollbackRefreshes++
        }

        override fun updateLocalPetAffection(affection: Float?) {
            if (affection != null) updatedAffection = affection
        }
    }

    private fun sampleRequest(clientId: String = "cid-1") = BattleResultRequest(
        monsterId = 101,
        areaId = 1,
        monsterType = "normal",
        result = "win",
        damageDealt = 50.0,
        damageTaken = 8.0,
        questionsAnswered = 4,
        correctAnswers = 4,
        skillType = "reading",
        algorithmMode = "ml_cat",
        clientBattleId = clientId,
    )

    @Test
    fun enqueueOnlineVerified_clearsOutboxWithoutInvalidation() = runBlocking {
        val outbox = FakeOutboxStore()
        val notifs = FakeNotificationStore()
        val gateway = FakeSyncGateway(online = true) {
            BattleSubmitOutcome.Verified(
                BattleResultResponse(
                    result = "win",
                    xpEarned = 25,
                    coinsEarned = 18,
                    damageDealt = 50.0,
                    levelUp = false,
                    newLevel = null,
                    statPointsAvailable = 0,
                    survivalHp = 92,
                    lostItem = null,
                    petAffection = 88.5,
                    message = "Victory!",
                )
            )
        }
        val manager = BattleSyncManager(outbox, notifs, gateway, clock = { 1000L })

        val result = manager.enqueueAndTrySync(
            request = sampleRequest(),
            monsterLabel = "Bamboo Slime",
            estimatedXp = 25,
            estimatedCoins = 18,
            survivalHp = 92,
        )

        assertEquals(25, result.xpEarned)
        assertEquals(0, outbox.entries.size)
        assertEquals(0, notifs.snapshot.size)
        assertEquals(88.5f, gateway.updatedAffection ?: -1f, 0.01f)
    }

    @Test
    fun enqueueOfflineThenRejectedOnReconnect_rollsBackAndCreatesUnreadAlert() = runBlocking {
        val outbox = FakeOutboxStore()
        val notifs = FakeNotificationStore()
        val gateway = FakeSyncGateway(online = false) {
            BattleSubmitOutcome.RejectedInvalid(400, "Plausibility cap exceeded")
        }
        val manager = BattleSyncManager(outbox, notifs, gateway, clock = { 2000L })

        val offlineRes = manager.enqueueAndTrySync(
            request = sampleRequest("cid-invalid"),
            monsterLabel = "Boss",
            estimatedXp = 120,
            estimatedCoins = 90,
            survivalHp = 80,
        )
        assertEquals("Victory saved locally!", offlineRes.message)
        assertEquals(1, gateway.optimisticCalls)
        assertEquals(1, gateway.questProgressCalls)
        assertEquals(1, outbox.entries.size)
        assertEquals(BattleSyncManager.TYPE_SYNC_PENDING, notifs.snapshot.first().type)

        // Simulate device reconnect -> server rejects invalid battle
        gateway.online = true
        manager.flushPendingQueue("tester")

        assertEquals(0, outbox.entries.size)
        assertEquals(1, gateway.rollbackRefreshes)
        val alert = notifs.snapshot.first()
        assertEquals(BattleSyncManager.TYPE_SESSION_INVALIDATED, alert.type)
        assertEquals(-120, alert.xpDelta)
        assertEquals(-90, alert.coinsDelta)
        assertTrue(!alert.isRead)
    }

    @Test
    fun flushQueueOnUnauthorized_preservesOutboxEntryForRelogin() = runBlocking {
        val outbox = FakeOutboxStore()
        val notifs = FakeNotificationStore()
        val gateway = FakeSyncGateway(online = false) {
            BattleSubmitOutcome.Unauthorized
        }
        val manager = BattleSyncManager(outbox, notifs, gateway, clock = { 3000L })

        manager.enqueueAndTrySync(
            request = sampleRequest("cid-401"),
            monsterLabel = "Guardian",
            estimatedXp = 40,
            estimatedCoins = 20,
            survivalHp = 75,
        )
        gateway.online = true
        manager.flushPendingQueue("tester")

        assertEquals(1, outbox.entries.size)
        assertEquals(0, gateway.rollbackRefreshes)
        assertTrue(notifs.snapshot.none { it.type == BattleSyncManager.TYPE_SESSION_INVALIDATED })
    }

    @Test
    fun engineSettingsManager_normalizesAndValidatesCustomServerUrl() {
        val settings = EngineSettingsManager(mlModelReadyProvider = { true })

        assertEquals(
            "https://demo123.ngrok-free.dev",
            settings.setCustomBaseUrl("  demo123.ngrok-free.dev/api/docs/ "),
        )
        assertEquals(
            "http://192.168.1.12:8001",
            settings.setCustomBaseUrl("http://192.168.1.12:8001/"),
        )
        assertEquals("", settings.setCustomBaseUrl("   "))
        assertNull(settings.setCustomBaseUrl("http://"))
    }

    private class FakeActionOutboxStore : BattleSyncManager.ActionOutboxStore {
        private var nextId = 1L
        val entries = mutableListOf<PendingSyncActionEntity>()

        fun add(username: String, type: String, targetKey: String, createdAt: Long = 100L) {
            entries.add(
                PendingSyncActionEntity(
                    id = nextId++,
                    username = username,
                    actionType = type,
                    targetKey = targetKey,
                    createdAt = createdAt,
                )
            )
        }

        override suspend fun getPendingForUser(username: String): List<PendingSyncActionEntity> =
            entries.filter { it.username == username }.sortedWith(compareBy({ it.createdAt }, { it.id }))

        override fun observePendingCount(username: String): Flow<Int> =
            MutableStateFlow(entries.count { it.username == username })

        override suspend fun deleteById(id: Long) {
            entries.removeAll { it.id == id }
        }

        override suspend fun markRetryFailure(id: Long, error: String?) {
            val idx = entries.indexOfFirst { it.id == id }
            if (idx >= 0) {
                entries[idx] = entries[idx].copy(retryCount = entries[idx].retryCount + 1, lastError = error)
            }
        }
    }

    @Test
    fun flushPendingQueue_drainsBattlesBeforeQueuedActionsInOrder() = runBlocking {
        val outbox = FakeOutboxStore()
        val actionOutbox = FakeActionOutboxStore()
        val notifs = FakeNotificationStore()
        val gateway = FakeSyncGateway(online = false) {
            BattleSubmitOutcome.Verified(
                BattleResultResponse(
                    result = "win",
                    xpEarned = 25,
                    coinsEarned = 18,
                    damageDealt = 50.0,
                    levelUp = false,
                    newLevel = null,
                    statPointsAvailable = 0,
                    survivalHp = 95,
                    lostItem = null,
                    message = "OK",
                )
            )
        }
        val manager = BattleSyncManager(
            outboxStore = outbox,
            notificationStore = notifs,
            syncGateway = gateway,
            actionOutboxStore = actionOutbox,
            clock = { 5000L },
        )

        manager.enqueueAndTrySync(
            request = sampleRequest("cid-seq-1"),
            monsterLabel = "Slime",
            estimatedXp = 25,
            estimatedCoins = 18,
            survivalHp = 95,
        )
        actionOutbox.add("tester", PendingSyncActionEntity.ACTION_EQUIP_PET, "7", createdAt = 100L)
        actionOutbox.add("tester", PendingSyncActionEntity.ACTION_CLAIM_QUEST, "kill_monsters_1", createdAt = 200L)

        gateway.online = true
        val syncResult = manager.flushPendingQueue("tester")

        assertTrue(syncResult.success)
        assertEquals(3, syncResult.syncedCount)
        assertEquals(0, syncResult.remainingPending)
        assertEquals(
            listOf("battle:cid-seq-1", "equip:7", "claim:kill_monsters_1"),
            gateway.callSequence,
        )
    }

    @Test
    fun enqueueInstantLocalSave_returnsOptimisticLevelUpWithoutBlocking() = runBlocking {
        val outbox = FakeOutboxStore()
        val notifs = FakeNotificationStore()
        val gateway = FakeSyncGateway(online = true) {
            BattleSubmitOutcome.TransientFailure("Should not block UI")
        }
        gateway.nextOptimisticOutcome = OptimisticBattleOutcome(
            levelUp = true,
            newLevel = 4,
            statPointsAvailable = 2,
            prestigeDiamonds = 0,
        )
        val manager = BattleSyncManager(
            outboxStore = outbox,
            notificationStore = notifs,
            syncGateway = gateway,
            backgroundScope = CoroutineScope(SupervisorJob()),
            clock = { 6000L },
        )

        val immediate = manager.enqueueAndTrySync(
            request = sampleRequest("cid-instant"),
            monsterLabel = "Wolf",
            estimatedXp = 80,
            estimatedCoins = 20,
            survivalHp = 88,
        )

        assertTrue(immediate.levelUp)
        assertEquals(4, immediate.newLevel)
        assertEquals(2, immediate.statPointsAvailable)
        assertEquals("Victory saved locally!", immediate.message)
        assertEquals(1, gateway.questProgressCalls)
    }
}
