package com.faldo.hsk_quest.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.faldo.hsk_quest.data.local.entity.CachedDailyQuestEntity

@Dao
interface CachedDailyQuestDao {

    @Query("SELECT * FROM cached_daily_quests WHERE username = :username LIMIT 1")
    suspend fun getForUser(username: String): CachedDailyQuestEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: CachedDailyQuestEntity)

    @Query("DELETE FROM cached_daily_quests WHERE username = :username")
    suspend fun deleteForUser(username: String)

    @Query("UPDATE cached_daily_quests SET username = :newUser WHERE username = :oldUser")
    suspend fun renameUser(oldUser: String, newUser: String)
}
