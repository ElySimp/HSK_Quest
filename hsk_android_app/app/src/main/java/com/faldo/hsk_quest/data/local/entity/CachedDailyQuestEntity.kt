package com.faldo.hsk_quest.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Stores the user's cached Daily Quests snapshot keyed by username and server UTC questDate.
 */
@Entity(tableName = "cached_daily_quests")
data class CachedDailyQuestEntity(
    @PrimaryKey val username: String,
    val questDate: String,
    val payloadJson: String,
    val updatedAt: Long,
)
