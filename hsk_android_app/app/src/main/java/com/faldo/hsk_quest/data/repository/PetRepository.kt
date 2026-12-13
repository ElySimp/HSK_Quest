package com.faldo.hsk_quest.data.repository

import com.faldo.hsk_quest.data.local.TokenManager
import com.faldo.hsk_quest.data.local.dao.CachedPetDao
import com.faldo.hsk_quest.data.local.dao.PendingSyncActionDao
import com.faldo.hsk_quest.data.local.entity.CachedPetEntity
import com.faldo.hsk_quest.data.local.entity.PendingSyncActionEntity
import com.faldo.hsk_quest.data.model.BlackjackActionRequest
import com.faldo.hsk_quest.data.model.BlackjackSettleRequest
import com.faldo.hsk_quest.data.model.BlackjackStateResponse
import com.faldo.hsk_quest.data.model.FeedPetRequest
import com.faldo.hsk_quest.data.model.FeedPetResponse
import com.faldo.hsk_quest.data.model.PetItem
import com.faldo.hsk_quest.data.model.PetListResponse
import com.faldo.hsk_quest.data.model.TreasureDiveCashoutRequest
import com.faldo.hsk_quest.data.model.TreasureDivePickRequest
import com.faldo.hsk_quest.data.model.TreasureDiveSettleRequest
import com.faldo.hsk_quest.data.model.TreasureDiveStateResponse
import com.faldo.hsk_quest.data.remote.ApiErrorParser
import com.faldo.hsk_quest.data.remote.ApiService
import com.faldo.hsk_quest.util.NetworkMonitor
import com.faldo.hsk_quest.util.Resource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Repository handling companion pet data, Room caching, optimistic equips, and mini-games.
 */
class PetRepository(
    private val api: ApiService,
    private val cachedPetDao: CachedPetDao? = null,
    private val pendingSyncActionDao: PendingSyncActionDao? = null,
    private val tokenManager: TokenManager? = null,
    private val networkMonitor: NetworkMonitor? = null,
) {

    @Volatile
    var cachedActivePet: PetItem? = null

    @Volatile
    var hasLoadedActivePet: Boolean = false

    @Volatile
    var cachedPetList: PetListResponse? = null

    private suspend fun currentUsername(): String = tokenManager?.getUsername() ?: "guest"

    fun clearMemoryCache() {
        cachedActivePet = null
        hasLoadedActivePet = false
        cachedPetList = null
    }

    suspend fun getCachedActivePetSnapshot(): PetItem? = withContext(Dispatchers.IO) {
        if (hasLoadedActivePet) return@withContext cachedActivePet
        val cached = cachedPetDao?.getActivePet(currentUsername())?.toModel()
        if (cached != null) {
            cachedActivePet = cached
            hasLoadedActivePet = true
        }
        cached
    }

    fun updateActivePetAffectionLocal(affection: Float) {
        val clamped = affection.coerceIn(0f, 100f)
        val currentActive = cachedActivePet?.copy(affection = clamped)
        cachedActivePet = currentActive
        cachedPetList = cachedPetList?.let { listResp ->
            val updatedPets = listResp.pets.map { p ->
                if (p.isActive || p.id == currentActive?.id) p.copy(affection = clamped) else p
            }
            listResp.copy(
                pets = updatedPets,
                activePet = currentActive ?: updatedPets.firstOrNull { it.isActive },
            )
        }
    }

    suspend fun saveActivePetAffectionLocal(affection: Float) {
        val clamped = affection.coerceIn(0f, 100f)
        updateActivePetAffectionLocal(clamped)
        withContext(Dispatchers.IO) {
            cachedPetDao?.updateActiveAffection(currentUsername(), clamped)
        }
    }

    private suspend fun hydrateFromRoomIfNeeded() {
        val username = currentUsername()
        val dao = cachedPetDao ?: return
        if (cachedPetList == null) {
            val entities = dao.getPetsForUser(username)
            if (entities.isNotEmpty()) {
                val items = entities.map { it.toModel() }
                val active = items.firstOrNull { it.isActive }
                cachedPetList = PetListResponse(pets = items, activePet = active)
                cachedActivePet = active
                hasLoadedActivePet = true
            }
        } else if (!hasLoadedActivePet) {
            val active = dao.getActivePet(username)?.toModel()
            if (active != null) {
                cachedActivePet = active
                hasLoadedActivePet = true
            }
        }
    }

    private suspend fun applyPendingEquipOverlay(list: PetListResponse): PetListResponse {
        val username = currentUsername()
        val pendingEquip = pendingSyncActionDao?.getPendingForUser(username)
            ?.lastOrNull { it.actionType == PendingSyncActionEntity.ACTION_EQUIP_PET }
            ?: return list
        val targetId = pendingEquip.targetKey.toIntOrNull() ?: return list
        if (list.pets.none { it.id == targetId }) return list
        val updated = list.pets.map { it.copy(isActive = it.id == targetId) }
        return PetListResponse(pets = updated, activePet = updated.firstOrNull { it.isActive })
    }

    suspend fun getActivePet(): Resource<PetItem?> = withContext(Dispatchers.IO) {
        val username = currentUsername()
        hydrateFromRoomIfNeeded()
        if (networkMonitor?.isOnline() == false && hasLoadedActivePet) {
            return@withContext Resource.Success(cachedActivePet)
        }
        try {
            val response = api.getActivePet()
            if (response.isSuccessful) {
                var body = response.body()
                val pendingEquipId = pendingSyncActionDao?.getPendingForUser(username)
                    ?.lastOrNull { it.actionType == PendingSyncActionEntity.ACTION_EQUIP_PET }
                    ?.targetKey?.toIntOrNull()
                if (pendingEquipId != null) {
                    val localMatch = cachedPetList?.pets?.firstOrNull { it.id == pendingEquipId }
                        ?: cachedPetDao?.getPetsForUser(username)?.firstOrNull { it.id == pendingEquipId }?.toModel()
                    if (localMatch != null) {
                        body = localMatch.copy(isActive = true)
                    }
                } else if (body != null) {
                    cachedPetDao?.upsertAll(listOf(CachedPetEntity.fromModel(username, body)))
                    cachedPetDao?.setActivePet(username, body.id)
                }
                cachedActivePet = body
                hasLoadedActivePet = true
                Resource.Success(body)
            } else if (hasLoadedActivePet) {
                Resource.Success(cachedActivePet)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            if (hasLoadedActivePet) {
                Resource.Success(cachedActivePet)
            } else {
                Resource.Error(e.message ?: "Failed to load active pet")
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to load active pet")
        }
    }

    suspend fun getPets(): Resource<PetListResponse> = withContext(Dispatchers.IO) {
        val username = currentUsername()
        hydrateFromRoomIfNeeded()
        if (networkMonitor?.isOnline() == false && cachedPetList != null) {
            return@withContext Resource.Success(cachedPetList!!)
        }
        try {
            val response = api.getPets()
            if (response.isSuccessful && response.body() != null) {
                val synced = applyPendingEquipOverlay(response.body()!!)
                cachedPetList = synced
                cachedActivePet = synced.activePet
                hasLoadedActivePet = true
                cachedPetDao?.replaceForUser(
                    username,
                    synced.pets.map { CachedPetEntity.fromModel(username, it) },
                )
                Resource.Success(synced)
            } else if (cachedPetList != null) {
                Resource.Success(cachedPetList!!)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            val cached = cachedPetList
            if (cached != null) {
                Resource.Success(cached)
            } else {
                Resource.Error(e.message ?: "Failed to load pets collection")
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to load pets collection")
        }
    }

    suspend fun equipPet(petId: Int): Resource<PetItem> = withContext(Dispatchers.IO) {
        val username = currentUsername()
        hydrateFromRoomIfNeeded()
        val optimisticTarget = cachedPetList?.pets?.firstOrNull { it.id == petId }?.copy(isActive = true)
            ?: cachedPetDao?.getPetsForUser(username)?.firstOrNull { it.id == petId }?.toModel()?.copy(isActive = true)

        if (optimisticTarget != null) {
            cachedActivePet = optimisticTarget
            hasLoadedActivePet = true
            cachedPetDao?.setActivePet(username, petId)
            cachedPetList = cachedPetList?.let { currentList ->
                currentList.copy(
                    pets = currentList.pets.map { it.copy(isActive = it.id == petId) },
                    activePet = optimisticTarget,
                )
            }
        }

        suspend fun enqueueEquip() {
            val actionDao = pendingSyncActionDao ?: return
            actionDao.deleteByType(username, PendingSyncActionEntity.ACTION_EQUIP_PET)
            actionDao.insert(
                PendingSyncActionEntity(
                    username = username,
                    actionType = PendingSyncActionEntity.ACTION_EQUIP_PET,
                    targetKey = petId.toString(),
                    createdAt = System.currentTimeMillis(),
                )
            )
        }

        if (networkMonitor?.isOnline() == false && optimisticTarget != null) {
            enqueueEquip()
            return@withContext Resource.Success(optimisticTarget)
        }

        try {
            val response = api.equipPet(petId)
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                pendingSyncActionDao?.deleteByType(username, PendingSyncActionEntity.ACTION_EQUIP_PET)
                cachedActivePet = body
                hasLoadedActivePet = true
                cachedPetDao?.setActivePet(username, body.id)
                cachedPetList = cachedPetList?.let { currentList ->
                    currentList.copy(
                        pets = currentList.pets.map { it.copy(isActive = it.id == body.id) },
                        activePet = body,
                    )
                }
                Resource.Success(body)
            } else if (response.code() >= 500 && optimisticTarget != null) {
                enqueueEquip()
                Resource.Success(optimisticTarget)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            if (optimisticTarget != null) {
                enqueueEquip()
                Resource.Success(optimisticTarget)
            } else {
                Resource.Error(e.message ?: "Failed to equip pet")
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to equip pet")
        }
    }

    suspend fun syncEquipPetDirect(petId: Int): ActionSyncOutcome = withContext(Dispatchers.IO) {
        try {
            val response = api.equipPet(petId)
            val body = response.body()
            when {
                response.isSuccessful && body != null -> {
                    cachedActivePet = body
                    hasLoadedActivePet = true
                    cachedPetDao?.setActivePet(currentUsername(), body.id)
                    cachedPetList = cachedPetList?.let { currentList ->
                        currentList.copy(
                            pets = currentList.pets.map { it.copy(isActive = it.id == body.id) },
                            activePet = body,
                        )
                    }
                    ActionSyncOutcome.Synced
                }
                response.code() == 401 -> ActionSyncOutcome.Unauthorized
                response.code() in listOf(400, 404, 409, 422) ->
                    ActionSyncOutcome.RejectedPermanent(response.code(), ApiErrorParser.parse(response))
                else -> ActionSyncOutcome.TransientFailure(ApiErrorParser.parse(response))
            }
        } catch (e: IOException) {
            ActionSyncOutcome.TransientFailure(AuthRepository.NETWORK_ERROR)
        } catch (e: Exception) {
            ActionSyncOutcome.TransientFailure(e.message ?: "Failed to sync equipped pet")
        }
    }

    suspend fun startTreasureDive(): Resource<TreasureDiveStateResponse> = withContext(Dispatchers.IO) {
        try {
            val response = api.startTreasureDive()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to start Dragon's Treasure Dive")
        }
    }

    suspend fun pickTreasureChest(gameToken: String, chestIndex: Int): Resource<TreasureDiveStateResponse> =
        withContext(Dispatchers.IO) {
            try {
                val response = api.pickTreasureChest(
                    TreasureDivePickRequest(gameToken = gameToken, chestIndex = chestIndex)
                )
                val body = response.body()
                if (response.isSuccessful && body != null) {
                    if (body.status != "playing") {
                        saveActivePetAffectionLocal(body.currentAffection)
                    }
                    Resource.Success(body)
                } else {
                    Resource.Error(ApiErrorParser.parse(response))
                }
            } catch (e: Exception) {
                Resource.Error(e.message ?: "Failed to open treasure chest")
            }
        }

    suspend fun cashoutTreasureDive(gameToken: String): Resource<TreasureDiveStateResponse> =
        withContext(Dispatchers.IO) {
            try {
                val response = api.cashoutTreasureDive(TreasureDiveCashoutRequest(gameToken = gameToken))
                val body = response.body()
                if (response.isSuccessful && body != null) {
                    saveActivePetAffectionLocal(body.currentAffection)
                    Resource.Success(body)
                } else {
                    Resource.Error(ApiErrorParser.parse(response))
                }
            } catch (e: Exception) {
                Resource.Error(e.message ?: "Failed to cash out Treasure Dive")
            }
        }

    suspend fun settleBlackjack(request: BlackjackSettleRequest): Resource<BlackjackStateResponse> = withContext(Dispatchers.IO) {
        try {
            val response = api.settleBlackjack(request)
            val body = response.body()
            if (response.isSuccessful && body != null) {
                saveActivePetAffectionLocal(body.currentAffection)
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to sync Blackjack")
        }
    }

    suspend fun settleTreasureDive(request: TreasureDiveSettleRequest): Resource<TreasureDiveStateResponse> =
        withContext(Dispatchers.IO) {
            try {
                val response = api.settleTreasureDive(request)
                val body = response.body()
                if (response.isSuccessful && body != null) {
                    saveActivePetAffectionLocal(body.currentAffection)
                    Resource.Success(body)
                } else {
                    Resource.Error(ApiErrorParser.parse(response))
                }
            } catch (e: Exception) {
                Resource.Error(e.message ?: "Failed to sync Dragon's Treasure Dive")
            }
        }

    suspend fun startBlackjack(): Resource<BlackjackStateResponse> = withContext(Dispatchers.IO) {
        try {
            val response = api.startBlackjack()
            val body = response.body()
            if (response.isSuccessful && body != null) {
                if (body.status != "playing") {
                    saveActivePetAffectionLocal(body.currentAffection)
                }
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to start Blackjack")
        }
    }

    suspend fun hitBlackjack(gameToken: String): Resource<BlackjackStateResponse> = withContext(Dispatchers.IO) {
        try {
            val response = api.hitBlackjack(BlackjackActionRequest(gameToken = gameToken))
            val body = response.body()
            if (response.isSuccessful && body != null) {
                if (body.status != "playing") {
                    saveActivePetAffectionLocal(body.currentAffection)
                }
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to hit card")
        }
    }

    suspend fun standBlackjack(gameToken: String): Resource<BlackjackStateResponse> = withContext(Dispatchers.IO) {
        try {
            val response = api.standBlackjack(BlackjackActionRequest(gameToken = gameToken))
            val body = response.body()
            if (response.isSuccessful && body != null) {
                saveActivePetAffectionLocal(body.currentAffection)
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to stand")
        }
    }

    suspend fun feedPet(foodId: String? = null): Resource<FeedPetResponse> = withContext(Dispatchers.IO) {
        try {
            val response = api.feedPet(FeedPetRequest(foodId = foodId))
            if (response.isSuccessful && response.body() != null) {
                val body = response.body()!!
                saveActivePetAffectionLocal(body.currentAffection)
                Resource.Success(body)
            } else {
                Resource.Error(ApiErrorParser.parse(response))
            }
        } catch (e: Exception) {
            Resource.Error(e.message ?: "Failed to feed pet")
        }
    }
}
