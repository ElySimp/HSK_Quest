package com.faldo.hsk_quest.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.faldo.hsk_quest.data.local.dao.AppNotificationDao
import com.faldo.hsk_quest.data.local.dao.CachedDailyQuestDao
import com.faldo.hsk_quest.data.local.dao.CachedPetDao
import com.faldo.hsk_quest.data.local.dao.PendingBattleSyncDao
import com.faldo.hsk_quest.data.local.dao.PendingSyncActionDao
import com.faldo.hsk_quest.data.local.dao.PlayerDao
import com.faldo.hsk_quest.data.local.dao.StageProgressDao
import com.faldo.hsk_quest.data.local.dao.VocabMasteryDao
import com.faldo.hsk_quest.data.local.entity.AppNotificationEntity
import com.faldo.hsk_quest.data.local.entity.CachedDailyQuestEntity
import com.faldo.hsk_quest.data.local.entity.CachedPetEntity
import com.faldo.hsk_quest.data.local.entity.PendingBattleSyncEntity
import com.faldo.hsk_quest.data.local.entity.PendingSyncActionEntity
import com.faldo.hsk_quest.data.local.entity.PlayerEntity
import com.faldo.hsk_quest.data.local.entity.StageProgressEntity
import com.faldo.hsk_quest.data.local.entity.VocabMasteryEntity

/**
 * Local Room database caching player stats, offline-first stage progression,
 * vocabulary mastery, pending battle sync outbox, and user notifications.
 */
@Database(
    entities = [
        PlayerEntity::class,
        StageProgressEntity::class,
        VocabMasteryEntity::class,
        PendingBattleSyncEntity::class,
        AppNotificationEntity::class,
        CachedPetEntity::class,
        CachedDailyQuestEntity::class,
        PendingSyncActionEntity::class,
    ],
    version = 7,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun playerDao(): PlayerDao
    abstract fun stageProgressDao(): StageProgressDao
    abstract fun vocabMasteryDao(): VocabMasteryDao
    abstract fun pendingBattleSyncDao(): PendingBattleSyncDao
    abstract fun appNotificationDao(): AppNotificationDao
    abstract fun cachedPetDao(): CachedPetDao
    abstract fun cachedDailyQuestDao(): CachedDailyQuestDao
    abstract fun pendingSyncActionDao(): PendingSyncActionDao

    companion object {
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_battle_sync` (
                        `clientBattleId` TEXT NOT NULL,
                        `username` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `monsterLabel` TEXT NOT NULL,
                        `estimatedXp` INTEGER NOT NULL,
                        `estimatedCoins` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `lastError` TEXT,
                        PRIMARY KEY(`clientBattleId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_notifications` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `username` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `xpDelta` INTEGER NOT NULL,
                        `coinsDelta` INTEGER NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE player_cache ADD COLUMN avatarUrl TEXT")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cached_pets` (
                        `id` INTEGER NOT NULL,
                        `username` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `petType` TEXT NOT NULL,
                        `rarity` TEXT NOT NULL,
                        `buffType` TEXT NOT NULL,
                        `buffTitle` TEXT,
                        `buffDescription` TEXT,
                        `affection` REAL NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `spriteKey` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cached_daily_quests` (
                        `username` TEXT NOT NULL,
                        `questDate` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`username`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pending_sync_actions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `username` TEXT NOT NULL,
                        `actionType` TEXT NOT NULL,
                        `targetKey` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `retryCount` INTEGER NOT NULL,
                        `lastError` TEXT
                    )
                    """.trimIndent()
                )
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "hsk_quest.db")
                .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                .build()
    }
}
