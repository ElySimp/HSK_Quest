package com.faldo.hsk_quest.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * In-app notification event explaining background battle verification results,
 * connectivity loss queues, or session invalidation rollbacks.
 */
@Entity(tableName = "app_notifications")
data class AppNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val username: String,
    val type: String,
    val title: String,
    val message: String,
    val xpDelta: Int = 0,
    val coinsDelta: Int = 0,
    val isRead: Boolean = false,
    val createdAt: Long,
)
