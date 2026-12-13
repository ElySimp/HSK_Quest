package com.faldo.hsk_quest.data

import com.faldo.hsk_quest.data.local.entity.AppNotificationEntity
import com.faldo.hsk_quest.data.local.entity.PendingBattleSyncEntity
import com.faldo.hsk_quest.data.model.BattleResultRequest
import com.faldo.hsk_quest.data.model.BattleResultResponse
import com.faldo.hsk_quest.data.repository.BattleRepository
import com.faldo.hsk_quest.data.repository.BattleSyncManager
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SyncConsistencyTest {

    private class InMemoryOutboxStore : BattleSyncManager.OutboxStore {
        private val items = linkedMapOf<String, PendingBattleSyncEntity>()
        private val flow = MutableStateFlow<List<PendingBattleSyncEntity>>(emptyList())

        override suspend fun upsert(entry: PendingBattleSyncEntity) {
            items[entry.clientBattleId] = entry
            flow.value = items.values.toList()
        }

        override suspend fun getPendingForUser(username: String): List<PendingBattleSyncEntity> =
            items.values.filter { it.username == username }.sortedBy { it.createdAt }

        override fun observePendingCount(username: String): Flow<Int> =
            flow.map { list -> list.count { it.username == username } }

        override suspend fun deleteById(clientBattleId: String) {
            items.remove(clientBattleId)
            flow.value = items.values.toList()
        }

        override suspend fun markRetryFailure(clientBattleId: String, error: String?) {
            val prev = items[clientBattleId] ?: return
            items[clientBattleId] = prev.copy(retryCount = prev.retryCount + 1, lastError = error)
            flow.value = items.values.toList()
        }
    }

    private class InMemoryNotificationStore : BattleSyncManager.NotificationStore {
        private val list = mutableListOf<AppNotificationEntity>()
        private val countFlow = MutableStateFlow(0)

        override suspend fun insert(notification: AppNotificationEntity): Long {
            list.add(notification)
            countFlow.value = list.size
            return list.size.toLong()
        }

        override fun observeForUser(username: String): Flow<List<AppNotificationEntity>> =
            MutableStateFlow(list.toList())

        override fun observeUnreadCount(username: String): Flow<Int> = countFlow
        override suspend fun markAllRead(username: String) {}
        override suspend fun clearForUser(username: String) {
            list.clear()
            countFlow.value = 0
        }
    }

    private fun sampleBattleRequest(clientId: String) = BattleResultRequest(
        monsterId = 101,
        areaId = 1,
        monsterType = "normal",
        result = "win",
        damageDealt = 40.0,
        damageTaken = 0.0,
        questionsAnswered = 4,
        correctAnswers = 4,
        skillType = "reading",
        clientBattleId = clientId,
    )

    @Test
    fun partialFlush_doesNotRefreshAuthoritativeProfileWhileBattlesRemainPending() = runBlocking {
        val outbox = InMemoryOutboxStore()
        val notifs = InMemoryNotificationStore()
        val gson = Gson()
        var submitCount = 0
        var refreshCalls = 0

        outbox.upsert(
            PendingBattleSyncEntity(
                clientBattleId = "b1",
                username = "hero",
                payloadJson = gson.toJson(sampleBattleRequest("b1")),
                monsterLabel = "Slime 1",
                estimatedXp = 20,
                estimatedCoins = 10,
                createdAt = 100L,
            )
        )
        outbox.upsert(
            PendingBattleSyncEntity(
                clientBattleId = "b2",
                username = "hero",
                payloadJson = gson.toJson(sampleBattleRequest("b2")),
                monsterLabel = "Slime 2",
                estimatedXp = 25,
                estimatedCoins = 12,
                createdAt = 200L,
            )
        )

        val gateway = object : BattleSyncManager.SyncGateway {
            override suspend fun currentUsername(): String = "hero"
            override fun isOnline(): Boolean = true
            override val isOnlineFlow: StateFlow<Boolean> = MutableStateFlow(true)

            override suspend fun submitBattleResult(
                request: BattleResultRequest,
                applyCacheUpdate: Boolean,
            ): BattleRepository.BattleSubmitOutcome {
                submitCount += 1
                return if (submitCount != 2) {
                    BattleRepository.BattleSubmitOutcome.Verified(
                        BattleResultResponse(
                            result = "win",
                            xpEarned = 20,
                            coinsEarned = 10,
                            damageDealt = 40.0,
                            levelUp = false,
                            newLevel = 1,
                            statPointsAvailable = 0,
                            survivalHp = 100,
                            lostItem = null,
                            message = "Victory!",
                        )
                    )
                } else {
                    BattleRepository.BattleSubmitOutcome.TransientFailure("Temporary timeout")
                }
            }

            override suspend fun applyOptimisticLocalRewards(
                username: String,
                request: BattleResultRequest,
                estimatedXp: Int,
                estimatedCoins: Int,
                survivalHp: Int,
            ) {}

            override suspend fun refreshAuthoritativeProfile() {
                refreshCalls += 1
            }

            override fun updateLocalPetAffection(affection: Float?) {}
        }

        val manager = BattleSyncManager(
            outboxStore = outbox,
            notificationStore = notifs,
            syncGateway = gateway,
        )

        val partial = manager.flushPendingQueue("hero")
        assertEquals(1, partial.syncedCount)
        assertEquals(1, partial.remainingPending)
        // Must NOT overwrite remaining optimistic battle b2 with partial server snapshot.
        assertEquals(0, refreshCalls)

        val finalSync = manager.flushPendingQueue("hero")
        assertEquals(1, finalSync.syncedCount)
        assertEquals(0, finalSync.remainingPending)
        // Once outbox is completely empty, authoritative refresh runs cleanly.
        assertEquals(1, refreshCalls)
    }
}
