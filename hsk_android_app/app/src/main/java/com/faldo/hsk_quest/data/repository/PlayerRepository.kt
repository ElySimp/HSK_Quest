package com.faldo.hsk_quest.data.repository

import com.faldo.hsk_quest.data.local.EngineSettingsManager
import com.faldo.hsk_quest.data.local.TokenManager
import com.faldo.hsk_quest.data.local.dao.AppNotificationDao
import com.faldo.hsk_quest.data.local.dao.CachedDailyQuestDao
import com.faldo.hsk_quest.data.local.dao.CachedPetDao
import com.faldo.hsk_quest.data.local.dao.PendingBattleSyncDao
import com.faldo.hsk_quest.data.local.dao.PendingSyncActionDao
import com.faldo.hsk_quest.data.local.dao.PlayerDao
import com.faldo.hsk_quest.data.local.dao.StageProgressDao
import com.faldo.hsk_quest.data.local.entity.PlayerEntity
import com.faldo.hsk_quest.data.local.entity.StageProgressEntity
import com.faldo.hsk_quest.data.model.AllocateStatRequest
import com.faldo.hsk_quest.data.model.AllocateStatsBatchRequest
import com.faldo.hsk_quest.data.model.ClearedStageDto
import com.faldo.hsk_quest.data.model.DailyClaimResponse
import com.faldo.hsk_quest.data.model.DailyStatusResponse
import com.faldo.hsk_quest.data.model.DevModeVerifyRequest
import com.faldo.hsk_quest.data.model.DevModeVerifyResponse
import com.faldo.hsk_quest.data.model.Player
import com.faldo.hsk_quest.data.model.PlayerProfileResponse
import com.faldo.hsk_quest.data.model.PlayerStats
import com.faldo.hsk_quest.data.model.UpdateProfileRequest
import com.faldo.hsk_quest.data.remote.ApiErrorParser
import com.faldo.hsk_quest.data.remote.ApiService
import com.faldo.hsk_quest.util.Resource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/**
 * Offline-first access to the player profile, stat allocations, and daily rewards.
 */
class PlayerRepository(
    private val api: ApiService,
    private val tokenManager: TokenManager,
    private val playerDao: PlayerDao,
    private val stageProgressDao: StageProgressDao? = null,
    private val pendingBattleSyncDao: PendingBattleSyncDao? = null,
    private val appNotificationDao: AppNotificationDao? = null,
    private val cachedPetDao: CachedPetDao? = null,
    private val cachedDailyQuestDao: CachedDailyQuestDao? = null,
    private val pendingSyncActionDao: PendingSyncActionDao? = null,
    private val engineSettingsManager: EngineSettingsManager? = null,
) {

    @Volatile
    var cachedDailyStatus: DailyStatusResponse? = null

    @Volatile
    var cachedMemoryPlayer: Player? = null

    private val localMutationEpoch = AtomicLong(0L)

    fun markLocalMutation() {
        localMutationEpoch.incrementAndGet()
    }

    fun onExternalLocalPlayerUpdated(player: Player) {
        cachedMemoryPlayer = player
        localMutationEpoch.incrementAndGet()
    }

    private suspend fun hasPendingLocalSync(username: String): Boolean {
        if (pendingBattleSyncDao?.getPendingForUser(username)?.isNotEmpty() == true) {
            return true
        }
        return pendingSyncActionDao?.getPendingForUser(username)?.isNotEmpty() == true
    }

    private suspend fun hydrateClearedStages(
        username: String,
        stages: List<ClearedStageDto>?,
        highestAreaCleared: Int,
    ) {
        val dao = stageProgressDao ?: return
        val existingById = dao.getAllProgress(username).associateBy { it.stageId }
        val now = System.currentTimeMillis()

        stages.orEmpty().forEach { s ->
            val type = s.monsterType.trim().lowercase()
            if (type !in setOf("normal", "elite", "boss") || s.areaId !in 1..9) return@forEach
            val idx = if (type == "boss") 1 else s.stageIndex.coerceIn(1, 4)
            val stageKey = "${username}_area${s.areaId}_${type}_$idx"
            val existing = existingById[stageKey]
            val mergedStars = maxOf(existing?.stars ?: 0, s.stars.coerceIn(1, 3))
            val mergedDamage = maxOf(existing?.highestDamage ?: 0, maxOf(0, s.highestDamage))

            if (existing == null || !existing.isCleared ||
                mergedStars > existing.stars || mergedDamage > existing.highestDamage
            ) {
                dao.saveStage(
                    StageProgressEntity(
                        stageId = stageKey,
                        username = username,
                        areaId = s.areaId,
                        monsterType = type,
                        stageIndex = idx,
                        isCleared = true,
                        clearedAt = existing?.clearedAt?.takeIf { it > 0L } ?: now,
                        stars = mergedStars,
                        highestDamage = mergedDamage,
                    )
                )
            }
        }

        val cappedHighest = highestAreaCleared.coerceIn(0, 9)
        for (areaId in 1..cappedHighest) {
            val bossKey = "${username}_area${areaId}_boss_1"
            val existingBoss = existingById[bossKey]
            if (existingBoss == null || !existingBoss.isCleared) {
                dao.saveStage(
                    StageProgressEntity(
                        stageId = bossKey,
                        username = username,
                        areaId = areaId,
                        monsterType = "boss",
                        stageIndex = 1,
                        isCleared = true,
                        clearedAt = existingBoss?.clearedAt?.takeIf { it > 0L } ?: now,
                        stars = maxOf(existingBoss?.stars ?: 0, 3),
                        highestDamage = existingBoss?.highestDamage ?: 0,
                    )
                )
            }
        }
    }

    fun clearMemoryCache() {
        cachedDailyStatus = null
        cachedMemoryPlayer = null
    }

    fun observeLocalPlayer(): Flow<Player?> =
        playerDao.observeLatest().map { entity ->
            entity?.toModel()?.also { cachedMemoryPlayer = it }
        }

    sealed class ProfileResult {
        data class Fresh(val player: Player) : ProfileResult()
        data class Cached(val player: Player) : ProfileResult()
        data object Unauthorized : ProfileResult()
        data class Failure(val message: String) : ProfileResult()
    }

    suspend fun fetchProfile(forceOverwriteWhenPending: Boolean = false): ProfileResult {
        val username = tokenManager.getUsername()
        // Never overwrite optimistic local stats with pre-sync server state while outbox items remain.
        if (!forceOverwriteWhenPending && username != null && hasPendingLocalSync(username)) {
            getLocalPlayerSnapshot()?.let { return ProfileResult.Cached(it) }
        }
        val epochBefore = localMutationEpoch.get()
        return try {
            val response = api.getMyProfile()
            val body = response.body()
            when {
                response.isSuccessful && body != null -> {
                    val mutatedDuringFetch = localMutationEpoch.get() != epochBefore
                    val pendingAfterFetch = username != null && hasPendingLocalSync(username)
                    if (!forceOverwriteWhenPending && (mutatedDuringFetch || pendingAfterFetch)) {
                        getLocalPlayerSnapshot()?.let { return ProfileResult.Cached(it) }
                    }
                    cachedMemoryPlayer = body
                    playerDao.upsert(PlayerEntity.fromModel(body))
                    hydrateClearedStages(body.username, body.clearedStages, body.stats.highestAreaCleared)
                    engineSettingsManager?.let { mgr ->
                        if (body.isTestAccount) {
                            if (mgr.isDevModeRevokedFor(body.username)) {
                                mgr.refreshDevModeForUser(body.username)
                            } else {
                                mgr.setDevModeUnlocked(body.username, true)
                            }
                        } else {
                            mgr.clearDevModeRevoked(body.username)
                            mgr.setDevModeUnlocked(body.username, false)
                        }
                    }
                    ProfileResult.Fresh(body)
                }
                response.code() == 401 -> ProfileResult.Unauthorized
                else -> cachedOr(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            cachedOr(AuthRepository.NETWORK_ERROR)
        }
    }

    suspend fun updateProfile(username: String, hskTarget: Int): Resource<PlayerProfileResponse> {
        return try {
            val response = api.updateProfile(
                UpdateProfileRequest(
                    username = username.trim(),
                    hskTarget = hskTarget,
                )
            )
            val body = response.body()
            if (response.isSuccessful && body != null) {
                val oldUsername = tokenManager.getUsername()
                if (!oldUsername.isNullOrBlank() && oldUsername != body.username) {
                    stageProgressDao?.renameUser(oldUsername, body.username)
                    pendingBattleSyncDao?.renameUser(oldUsername, body.username)
                    appNotificationDao?.renameUser(oldUsername, body.username)
                    cachedPetDao?.renameUser(oldUsername, body.username)
                    cachedDailyQuestDao?.renameUser(oldUsername, body.username)
                    pendingSyncActionDao?.renameUser(oldUsername, body.username)
                    engineSettingsManager?.renameDevModeUser(oldUsername, body.username)
                }
                cachedMemoryPlayer = body
                localMutationEpoch.incrementAndGet()
                playerDao.upsert(PlayerEntity.fromModel(body))
                tokenManager.updateUsername(body.username)
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            Resource.Error(AuthRepository.NETWORK_ERROR)
        }
    }

    suspend fun verifyDevMode(passcode: String): Resource<DevModeVerifyResponse> {
        return try {
            val response = api.verifyDevMode(DevModeVerifyRequest(passcode.trim()))
            val body = response.body()
            if (response.isSuccessful && body != null && body.devModeUnlocked) {
                val username = tokenManager.getUsername() ?: "guest"
                engineSettingsManager?.onDevPasscodeVerified(username)
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            Resource.Error(AuthRepository.NETWORK_ERROR)
        }
    }

    suspend fun exitDevMode(): Resource<DevModeVerifyResponse> {
        val username = tokenManager.getUsername() ?: "guest"
        engineSettingsManager?.exitDevMode(username)
        val cachedLocal = getLocalPlayerSnapshot()
        if (cachedLocal != null && cachedLocal.isTestAccount) {
            val updated = cachedLocal.copy(isTestAccount = false)
            cachedMemoryPlayer = updated
            localMutationEpoch.incrementAndGet()
            playerDao.upsert(PlayerEntity.fromModel(updated))
        }
        return try {
            val response = api.exitDevMode()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                Resource.Success(body)
            } else {
                Resource.Success(
                    DevModeVerifyResponse(
                        devModeUnlocked = false,
                        isTestAccount = false,
                        message = "Exited Research & Developer Mode. Passcode required to unlock again.",
                    )
                )
            }
        } catch (_: IOException) {
            Resource.Success(
                DevModeVerifyResponse(
                    devModeUnlocked = false,
                    isTestAccount = false,
                    message = "Exited Developer Mode on this device. Passcode required to unlock again.",
                )
            )
        }
    }

    suspend fun allocateStat(statName: String): Resource<PlayerStats> {
        return applyStatAllocationCall { api.allocateStat(AllocateStatRequest(statName)) }
    }

    suspend fun allocateStatsBatch(str: Int, dex: Int, def: Int, vit: Int): Resource<PlayerStats> {
        return applyStatAllocationCall {
            api.allocateStatsBatch(
                AllocateStatsBatchRequest(
                    statStr = str,
                    statDex = dex,
                    statDef = def,
                    statVit = vit,
                )
            )
        }
    }

    private suspend fun applyStatAllocationCall(
        call: suspend () -> retrofit2.Response<PlayerStats>,
    ): Resource<PlayerStats> {
        return try {
            val response = call()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                val username = tokenManager.getUsername()
                if (username != null) {
                    val cached = playerDao.getByUsername(username)
                    if (cached != null) {
                        val updated = cached.toModel().copy(stats = body)
                        cachedMemoryPlayer = updated
                        localMutationEpoch.incrementAndGet()
                        playerDao.upsert(PlayerEntity.fromModel(updated))
                    }
                }
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            Resource.Error(AuthRepository.NETWORK_ERROR)
        }
    }

    suspend fun getDailyStatus(): Resource<DailyStatusResponse> {
        return try {
            val response = api.getDailyStatus()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                cachedDailyStatus = body
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            Resource.Error(AuthRepository.NETWORK_ERROR)
        }
    }

    suspend fun claimDaily(): Resource<DailyClaimResponse> {
        return try {
            val response = api.claimDaily()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                cachedDailyStatus = cachedDailyStatus?.copy(
                    canClaim = false,
                    streak = body.streak,
                ) ?: DailyStatusResponse(
                    canClaim = false,
                    streak = body.streak,
                    coinsReward = body.coinsAwarded,
                )
                // Update coins in cached profile
                val username = tokenManager.getUsername()
                if (username != null) {
                    val cached = playerDao.getByUsername(username)
                    if (cached != null) {
                        val updated = cached.toModel()
                        val updatedStats = updated.stats.copy(coins = body.totalCoins)
                        val refreshed = updated.copy(stats = updatedStats)
                        cachedMemoryPlayer = refreshed
                        localMutationEpoch.incrementAndGet()
                        playerDao.upsert(PlayerEntity.fromModel(refreshed))
                    }
                }
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            Resource.Error(AuthRepository.NETWORK_ERROR)
        }
    }

    suspend fun getLocalPlayerSnapshot(): Player? {
        cachedMemoryPlayer?.let { return it }
        val username = tokenManager.getUsername() ?: return null
        return playerDao.getByUsername(username)?.toModel()?.also {
            cachedMemoryPlayer = it
        }
    }

    suspend fun applyLocalStatsPatch(
        coins: Int? = null,
        diamonds: Int? = null,
        hp: Int? = null,
        maxHp: Int? = null,
    ) {
        val current = getLocalPlayerSnapshot() ?: return
        val nextHp = hp ?: current.stats.hp
        val patched = current.copy(
            stats = current.stats.copy(
                coins = coins ?: current.stats.coins,
                diamonds = diamonds ?: current.stats.diamonds,
                hp = nextHp,
                maxHp = maxHp ?: current.stats.maxHp,
                survivalHp = if (hp != null) nextHp else current.stats.survivalHp,
            )
        )
        cachedMemoryPlayer = patched
        localMutationEpoch.incrementAndGet()
        playerDao.upsert(PlayerEntity.fromModel(patched))
    }

    suspend fun uploadAvatar(
        bytes: ByteArray,
        mimeType: String,
        localCacheFile: File?,
    ): Resource<PlayerProfileResponse> {
        runCatching {
            localCacheFile?.parentFile?.mkdirs()
            localCacheFile?.writeBytes(bytes)
        }
        return try {
            val bodyPart = MultipartBody.Part.createFormData(
                "file",
                "avatar.jpg",
                bytes.toRequestBody(mimeType.toMediaType()),
            )
            val response = api.uploadAvatar(bodyPart)
            val body = response.body()
            if (response.isSuccessful && body != null) {
                cachedMemoryPlayer = body
                localMutationEpoch.incrementAndGet()
                playerDao.upsert(PlayerEntity.fromModel(body))
                Resource.Success(body)
            } else if (response.code() == 404) {
                Resource.Error("Avatar upload endpoint unavailable on server. Please update backend and try again.")
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            Resource.Error("Upload failed while offline. Please retry when you are back online.")
        }
    }

    suspend fun deleteAvatar(localCacheFile: File?): Resource<PlayerProfileResponse> {
        return try {
            val response = api.deleteAvatar()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                runCatching { localCacheFile?.delete() }
                cachedMemoryPlayer = body
                localMutationEpoch.incrementAndGet()
                playerDao.upsert(PlayerEntity.fromModel(body))
                Resource.Success(body)
            } else if (response.code() == 404) {
                runCatching { localCacheFile?.delete() }
                val local = getLocalPlayerSnapshot()
                if (local != null) {
                    val cleared = local.copy(avatarUrl = null)
                    cachedMemoryPlayer = cleared
                    playerDao.upsert(PlayerEntity.fromModel(cleared))
                }
                Resource.Error("Removed local avatar — restart backend server to sync removal.")
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            Resource.Error(AuthRepository.NETWORK_ERROR)
        }
    }

    private suspend fun cachedOr(message: String): ProfileResult {
        val username = tokenManager.getUsername() ?: return ProfileResult.Failure(message)
        val cached = playerDao.getByUsername(username)
        return if (cached != null) {
            ProfileResult.Cached(cached.toModel())
        } else {
            ProfileResult.Failure(message)
        }
    }
}
