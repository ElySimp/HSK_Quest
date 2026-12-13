package com.faldo.hsk_quest.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.faldo.hsk_quest.data.local.entity.PendingSyncActionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingSyncActionDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(action: PendingSyncActionEntity): Long

    @Query("SELECT * FROM pending_sync_actions WHERE username = :username ORDER BY createdAt ASC, id ASC")
    suspend fun getPendingForUser(username: String): List<PendingSyncActionEntity>

    @Query("SELECT COUNT(*) FROM pending_sync_actions WHERE username = :username")
    fun observePendingCount(username: String): Flow<Int>

    @Query("DELETE FROM pending_sync_actions WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM pending_sync_actions WHERE username = :username AND actionType = :actionType")
    suspend fun deleteByType(username: String, actionType: String)

    @Query("DELETE FROM pending_sync_actions WHERE username = :username AND actionType = :actionType AND targetKey = :targetKey")
    suspend fun deleteByTypeAndTarget(username: String, actionType: String, targetKey: String)

    @Query("UPDATE pending_sync_actions SET retryCount = retryCount + 1, lastError = :error WHERE id = :id")
    suspend fun markRetryFailure(id: Long, error: String?)

    @Query("UPDATE pending_sync_actions SET username = :newUser WHERE username = :oldUser")
    suspend fun renameUser(oldUser: String, newUser: String)
}
