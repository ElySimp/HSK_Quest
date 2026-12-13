package com.faldo.hsk_quest.ui.character

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.faldo.hsk_quest.data.local.TokenManager
import com.faldo.hsk_quest.data.model.PetItem
import com.faldo.hsk_quest.data.model.Player
import com.faldo.hsk_quest.data.repository.AuthRepository
import com.faldo.hsk_quest.data.repository.BattleSyncManager
import com.faldo.hsk_quest.data.repository.PetRepository
import com.faldo.hsk_quest.data.repository.PlayerRepository
import com.faldo.hsk_quest.util.Resource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

class CharacterViewModel(
    private val playerRepository: PlayerRepository,
    val authRepository: AuthRepository? = null,
    private val petRepository: PetRepository? = null,
    private val battleSyncManager: BattleSyncManager? = null,
    private val tokenManager: TokenManager? = null,
) : ViewModel() {

    sealed class UiState {
        data object Loading : UiState()
        data class Loaded(val player: Player) : UiState()
        data class Error(val message: String) : UiState()
    }

    data class StagedStatAllocation(
        val str: Int = 0,
        val dex: Int = 0,
        val def: Int = 0,
        val vit: Int = 0,
    ) {
        val total: Int get() = str + dex + def + vit

        fun countFor(statName: String): Int = when (statName) {
            "str" -> str
            "dex" -> dex
            "def" -> def
            "vit" -> vit
            else -> 0
        }
    }

    private val _state = MutableStateFlow<UiState>(UiState.Loading)
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _stagedStats = MutableStateFlow(StagedStatAllocation())
    val stagedStats: StateFlow<StagedStatAllocation> = _stagedStats.asStateFlow()

    private val _isAllocating = MutableStateFlow(false)
    val isAllocating: StateFlow<Boolean> = _isAllocating.asStateFlow()

    private val _isUploadingAvatar = MutableStateFlow(false)
    val isUploadingAvatar: StateFlow<Boolean> = _isUploadingAvatar.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _activePet = MutableStateFlow<PetItem?>(petRepository?.cachedActivePet)
    val activePet: StateFlow<PetItem?> = _activePet.asStateFlow()

    private val _pendingSyncCount = MutableStateFlow(0)
    val pendingSyncCount: StateFlow<Int> = _pendingSyncCount.asStateFlow()

    private val _isSyncingCloud = MutableStateFlow(false)
    val isSyncingCloud: StateFlow<Boolean> = _isSyncingCloud.asStateFlow()

    init {
        viewModelScope.launch {
            playerRepository.observeLocalPlayer().collect { localPlayer ->
                if (localPlayer != null) {
                    _state.value = UiState.Loaded(localPlayer)
                    if (_stagedStats.value.total > localPlayer.stats.unspentStatPoints) {
                        _stagedStats.value = StagedStatAllocation()
                    }
                }
            }
        }
        val syncManager = battleSyncManager
        if (syncManager != null) {
            viewModelScope.launch {
                val username = tokenManager?.getUsername() ?: "guest"
                syncManager.observeTotalPendingCount(username).collect { count ->
                    _pendingSyncCount.value = count
                }
            }
        }
    }

    fun clearToastMessage() {
        _toastMessage.value = null
    }

    fun loadProfile() {
        viewModelScope.launch {
            if (_state.value !is UiState.Loaded) {
                _state.value = UiState.Loading
            }
            petRepository?.getCachedActivePetSnapshot()?.let { cached ->
                _activePet.value = cached
            }
            when (val r = playerRepository.fetchProfile()) {
                is PlayerRepository.ProfileResult.Fresh -> {
                    _state.value = UiState.Loaded(r.player)
                }
                is PlayerRepository.ProfileResult.Cached -> {
                    _state.value = UiState.Loaded(r.player)
                }
                is PlayerRepository.ProfileResult.Failure -> {
                    if (_state.value !is UiState.Loaded) {
                        _state.value = UiState.Error(r.message)
                    }
                }
                PlayerRepository.ProfileResult.Unauthorized -> {
                    _state.value = UiState.Error("Session expired")
                }
            }
            if (petRepository != null) {
                when (val petRes = petRepository.getActivePet()) {
                    is Resource.Success -> _activePet.value = petRes.data
                    else -> {}
                }
            }
        }
    }

    fun syncCloudNow() {
        val syncManager = battleSyncManager ?: return
        if (_isSyncingCloud.value) return
        _isSyncingCloud.value = true
        viewModelScope.launch {
            val result = syncManager.syncAllNow()
            petRepository?.cachedActivePet?.let { _activePet.value = it }
            _toastMessage.value = result.message
            _isSyncingCloud.value = false
        }
    }

    fun incrementStagedStat(statName: String, delta: Int = 1) {
        if (_isAllocating.value) return
        val current = (_state.value as? UiState.Loaded)?.player ?: return
        val cur = _stagedStats.value
        val remaining = (current.stats.unspentStatPoints - cur.total).coerceAtLeast(0)
        val add = delta.coerceIn(0, remaining)
        if (add <= 0) return

        _stagedStats.value = when (statName) {
            "str" -> cur.copy(str = cur.str + add)
            "dex" -> cur.copy(dex = cur.dex + add)
            "def" -> cur.copy(def = cur.def + add)
            "vit" -> cur.copy(vit = cur.vit + add)
            else -> cur
        }
    }

    fun decrementStagedStat(statName: String) {
        if (_isAllocating.value) return
        val cur = _stagedStats.value
        _stagedStats.value = when (statName) {
            "str" -> if (cur.str > 0) cur.copy(str = cur.str - 1) else cur
            "dex" -> if (cur.dex > 0) cur.copy(dex = cur.dex - 1) else cur
            "def" -> if (cur.def > 0) cur.copy(def = cur.def - 1) else cur
            "vit" -> if (cur.vit > 0) cur.copy(vit = cur.vit - 1) else cur
            else -> cur
        }
    }

    fun resetStagedStats() {
        if (_isAllocating.value) return
        _stagedStats.value = StagedStatAllocation()
    }

    fun confirmStagedAllocation() {
        if (_isAllocating.value) return
        val current = (_state.value as? UiState.Loaded)?.player ?: return
        val staged = _stagedStats.value
        if (staged.total <= 0) return
        if (staged.total > current.stats.unspentStatPoints) {
            _stagedStats.value = StagedStatAllocation()
            _toastMessage.value = "Staged points exceed available stat points."
            return
        }

        _isAllocating.value = true
        viewModelScope.launch {
            when (val r = playerRepository.allocateStatsBatch(staged.str, staged.dex, staged.def, staged.vit)) {
                is Resource.Success -> {
                    _stagedStats.value = StagedStatAllocation()
                    _state.value = UiState.Loaded(current.copy(stats = r.data))
                    _toastMessage.value = "Allocated +${staged.total} stat point(s)!"
                }
                is Resource.Error -> {
                    _toastMessage.value = r.message
                }
                Resource.Loading -> {}
            }
            _isAllocating.value = false
        }
    }

    fun allocateStat(statName: String) {
        if (_isAllocating.value) return
        val current = (_state.value as? UiState.Loaded)?.player ?: return
        if (current.stats.unspentStatPoints <= 0) return

        _isAllocating.value = true
        viewModelScope.launch {
            when (val r = playerRepository.allocateStat(statName)) {
                is Resource.Success -> {
                    _state.value = UiState.Loaded(current.copy(stats = r.data))
                }
                is Resource.Error -> {
                    _toastMessage.value = r.message
                }
                Resource.Loading -> {}
            }
            _isAllocating.value = false
        }
    }

    fun updateProfile(username: String, hskTarget: Int) {
        val trimmed = username.trim()
        if (!com.faldo.hsk_quest.util.Constants.USERNAME_REGEX.matches(trimmed)) {
            _toastMessage.value = "Username: 3-50 chars, letters/numbers/_ only"
            return
        }
        viewModelScope.launch {
            when (val r = playerRepository.updateProfile(trimmed, hskTarget)) {
                is Resource.Success -> {
                    _state.value = UiState.Loaded(r.data)
                    _toastMessage.value = "Profile updated! Target: HSK ${r.data.hskTarget}"
                }
                is Resource.Error -> {
                    _toastMessage.value = r.message
                }
                Resource.Loading -> {}
            }
        }
    }

    fun uploadAvatar(bytes: ByteArray, mimeType: String, localCacheFile: File?) {
        if (_isUploadingAvatar.value) return
        _isUploadingAvatar.value = true
        viewModelScope.launch {
            when (val r = playerRepository.uploadAvatar(bytes, mimeType, localCacheFile)) {
                is Resource.Success -> {
                    _state.value = UiState.Loaded(r.data)
                    _toastMessage.value = "Profile photo updated!"
                }
                is Resource.Error -> {
                    _toastMessage.value = r.message
                }
                Resource.Loading -> {}
            }
            _isUploadingAvatar.value = false
        }
    }

    fun removeAvatar(localCacheFile: File?) {
        if (_isUploadingAvatar.value) return
        _isUploadingAvatar.value = true
        viewModelScope.launch {
            when (val r = playerRepository.deleteAvatar(localCacheFile)) {
                is Resource.Success -> {
                    _state.value = UiState.Loaded(r.data)
                    _toastMessage.value = "Profile photo removed."
                }
                is Resource.Error -> {
                    _toastMessage.value = r.message
                }
                Resource.Loading -> {}
            }
            _isUploadingAvatar.value = false
        }
    }

    companion object {
        fun factory(
            playerRepository: PlayerRepository,
            authRepository: AuthRepository? = null,
            petRepository: PetRepository? = null,
            battleSyncManager: BattleSyncManager? = null,
            tokenManager: TokenManager? = null,
        ): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    CharacterViewModel(
                        playerRepository = playerRepository,
                        authRepository = authRepository,
                        petRepository = petRepository,
                        battleSyncManager = battleSyncManager,
                        tokenManager = tokenManager,
                    )
                }
            }
    }
}
