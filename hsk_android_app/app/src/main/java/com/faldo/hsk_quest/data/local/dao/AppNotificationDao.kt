package com.faldo.hsk_quest.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.faldo.hsk_quest.data.local.entity.AppNotificationEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AppNotificationDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(notification: AppNotificationEntity): Long

    @Query("SELECT * FROM app_notifications WHERE username = :username ORDER BY createdAt DESC, id DESC LIMIT 100")
    fun observeForUser(username: String): Flow<List<AppNotificationEntity>>

    @Query("SELECT COUNT(*) FROM app_notifications WHERE username = :username AND isRead = 0")
    fun observeUnreadCount(username: String): Flow<Int>

    @Query("UPDATE app_notifications SET isRead = 1 WHERE username = :username AND isRead = 0")
    suspend fun markAllRead(username: String)

    @Query("DELETE FROM app_notifications WHERE username = :username")
    suspend fun clearForUser(username: String)

    @Query("UPDATE app_notifications SET username = :newUser WHERE username = :oldUser")
    suspend fun renameUser(oldUser: String, newUser: String)
}
