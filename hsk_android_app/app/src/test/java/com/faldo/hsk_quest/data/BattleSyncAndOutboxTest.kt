package com.faldo.hsk_quest.data

import com.faldo.hsk_quest.data.local.EngineSettingsManager
import com.faldo.hsk_quest.data.local.entity.AppNotificationEntity
import com.faldo.hsk_quest.data.local.entity.PendingBattleSyncEntity
import com.faldo.hsk_quest.data.model.BattleResultRequest
import com.faldo.hsk_quest.data.model.BattleResultResponse
import com.faldo.hsk_quest.data.repository.BattleRepository.BattleSubmitOutcome
import com.faldo.hsk_quest.data.repository.BattleSyncManager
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
        var updatedAffection: Float? = null

        override suspend fun currentUsername(): String = "tester"
        override fun isOnline(): Boolean = online
        override val isOnlineFlow: StateFlow<Boolean> = _onlineFlow

        override suspend fun submitBattleResult(
            request: BattleResultRequest,
            applyCacheUpdate: Boolean,
        ): BattleSubmitOutcome = handler(request)

        override suspend fun applyOptimisticLocalRewards(
            username: String,
            request: BattleResultRequest,
            estimatedXp: Int,
            estimatedCoins: Int,
            survivalHp: Int,
        ) {
            optimisticCalls++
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
        assertEquals("Saved offline! Pending background verification.", offlineRes.message)
        assertEquals(1, gateway.optimisticCalls)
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
}
