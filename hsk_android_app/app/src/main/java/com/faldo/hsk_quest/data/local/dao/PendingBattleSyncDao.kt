package com.faldo.hsk_quest.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.faldo.hsk_quest.data.local.entity.PendingBattleSyncEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingBattleSyncDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: PendingBattleSyncEntity)

    @Query("SELECT * FROM pending_battle_sync WHERE username = :username ORDER BY createdAt ASC")
    suspend fun getPendingForUser(username: String): List<PendingBattleSyncEntity>

    @Query("SELECT COUNT(*) FROM pending_battle_sync WHERE username = :username")
    fun observePendingCount(username: String): Flow<Int>

    @Query("DELETE FROM pending_battle_sync WHERE clientBattleId = :clientBattleId")
    suspend fun deleteById(clientBattleId: String)

    @Query("UPDATE pending_battle_sync SET retryCount = retryCount + 1, lastError = :error WHERE clientBattleId = :clientBattleId")
    suspend fun markRetryFailure(clientBattleId: String, error: String?)

    @Query("UPDATE pending_battle_sync SET username = :newUser WHERE username = :oldUser")
    suspend fun renameUser(oldUser: String, newUser: String)
}
