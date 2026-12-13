package com.faldo.hsk_quest.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local outbox entry for non-battle offline mutations (equipping pets, claiming quests)
 * that flush sequentially after pending battle results are verified.
 */
@Entity(tableName = "pending_sync_actions")
data class PendingSyncActionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val username: String,
    val actionType: String,
    val targetKey: String,
    val payloadJson: String = "",
    val createdAt: Long,
    val retryCount: Int = 0,
    val lastError: String? = null,
) {
    companion object {
        const val ACTION_EQUIP_PET = "EQUIP_PET"
        const val ACTION_CLAIM_QUEST = "CLAIM_QUEST"
        const val ACTION_CLAIM_ALL_QUESTS = "CLAIM_ALL_QUESTS"
    }
}
