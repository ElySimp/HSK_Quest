package com.faldo.hsk_quest.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local outbox entry for a completed battle waiting to be verified by the backend.
 */
@Entity(tableName = "pending_battle_sync")
data class PendingBattleSyncEntity(
    @PrimaryKey val clientBattleId: String,
    val username: String,
    val payloadJson: String,
    val monsterLabel: String,
    val estimatedXp: Int,
    val estimatedCoins: Int,
    val createdAt: Long,
    val retryCount: Int = 0,
    val lastError: String? = null,
)
