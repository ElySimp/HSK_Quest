package com.faldo.hsk_quest.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.faldo.hsk_quest.data.model.PetItem

/**
 * Local Room cache entry representing an owned companion spirit for a user.
 */
@Entity(tableName = "cached_pets")
data class CachedPetEntity(
    @PrimaryKey val id: Int,
    val username: String,
    val name: String,
    val petType: String,
    val rarity: String,
    val buffType: String,
    val buffTitle: String?,
    val buffDescription: String?,
    val affection: Float,
    val isActive: Boolean,
    val spriteKey: String,
    val updatedAt: Long,
) {
    fun toModel(): PetItem = PetItem(
        id = id,
        name = name,
        petType = petType,
        rarity = rarity,
        buffType = buffType,
        buffTitle = buffTitle,
        buffDescription = buffDescription,
        affection = affection,
        isActive = isActive,
        spriteKey = spriteKey,
    )

    companion object {
        fun fromModel(username: String, pet: PetItem, updatedAt: Long = System.currentTimeMillis()): CachedPetEntity =
            CachedPetEntity(
                id = pet.id,
                username = username,
                name = pet.name,
                petType = pet.petType,
                rarity = pet.rarity,
                buffType = pet.buffType,
                buffTitle = pet.buffTitle,
                buffDescription = pet.buffDescription,
                affection = pet.affection,
                isActive = pet.isActive,
                spriteKey = pet.spriteKey,
                updatedAt = updatedAt,
            )
    }
}
