package com.faldo.hsk_quest.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.faldo.hsk_quest.data.local.entity.CachedPetEntity

@Dao
interface CachedPetDao {

    @Query("SELECT * FROM cached_pets WHERE username = :username ORDER BY isActive DESC, id ASC")
    suspend fun getPetsForUser(username: String): List<CachedPetEntity>

    @Query("SELECT * FROM cached_pets WHERE username = :username AND isActive = 1 LIMIT 1")
    suspend fun getActivePet(username: String): CachedPetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(pets: List<CachedPetEntity>)

    @Query("DELETE FROM cached_pets WHERE username = :username")
    suspend fun deleteForUser(username: String)

    @Transaction
    suspend fun replaceForUser(username: String, pets: List<CachedPetEntity>) {
        deleteForUser(username)
        if (pets.isNotEmpty()) {
            upsertAll(pets)
        }
    }

    @Query("UPDATE cached_pets SET isActive = CASE WHEN id = :petId THEN 1 ELSE 0 END WHERE username = :username")
    suspend fun setActivePet(username: String, petId: Int)

    @Query("UPDATE cached_pets SET affection = :affection WHERE username = :username AND isActive = 1")
    suspend fun updateActiveAffection(username: String, affection: Float)

    @Query("UPDATE cached_pets SET username = :newUser WHERE username = :oldUser")
    suspend fun renameUser(oldUser: String, newUser: String)
}
