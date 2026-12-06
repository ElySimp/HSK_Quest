package com.faldo.hsk_quest.ui.pet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.faldo.hsk_quest.data.model.BlackjackSettleRequest
import com.faldo.hsk_quest.data.model.BlackjackStateResponse
import com.faldo.hsk_quest.data.model.InventoryItem
import com.faldo.hsk_quest.data.model.PetItem
import com.faldo.hsk_quest.data.model.Player
import com.faldo.hsk_quest.data.model.ShopItem
import com.faldo.hsk_quest.data.model.TreasureDiveSettleRequest
import com.faldo.hsk_quest.data.model.TreasureDiveStateResponse
import com.faldo.hsk_quest.data.repository.PetRepository
import com.faldo.hsk_quest.data.repository.PlayerRepository
import com.faldo.hsk_quest.data.repository.ShopRepository
import com.faldo.hsk_quest.util.Resource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import kotlin.random.Random

enum class DivePhase {
    IDLE,
    REVEAL_SAFE,
    CLOSING,
    TRAPPED,
    CASHED_OUT,
    JACKPOT,
}

data class LocalTreasureDiveUiState(
    val roundId: String,
    val phase: DivePhase,
    val floor: Int,
    val maxFloors: Int = 4,
    val stakeCoins: Int = 10,
    val preBetCoins: Int,
    val clearedFloors: Int,
    val trapIndices: List<Int>,
    val pickedChests: List<Int>,
    val pickedChestIndex: Int? = null,
    val revealedTrapIndex: Int? = null,
    val currentPayoutCoins: Int = 0,
    val currentAffectionReward: Float = 0f,
    val nextPayoutCoins: Int = 12,
    val nextAffectionReward: Float = 6f,
    val remainingCoins: Int = 0,
    val affectionDelta: Float = 0f,
    val currentAffection: Float = 0f,
    val lastFloorRewardText: String? = null,
    val message: String = "",
)

/**
 * ViewModel for the Companion Pet Sanctuary, handling Tamagotchi care,
 * food inventory bag feeding, Dragon's Treasure Dive & Blackjack mini-games,
 * and rarity-sorted companion equipping.
 */
class PetViewModel(
    private val petRepository: PetRepository,
    private val shopRepository: ShopRepository,
    private val playerRepository: PlayerRepository,
) : ViewModel() {

    private val _activePet = MutableStateFlow<PetItem?>(
        petRepository.cachedActivePet ?: petRepository.cachedPetList?.activePet
    )
    val activePet: StateFlow<PetItem?> = _activePet.asStateFlow()

    private val _petList = MutableStateFlow<List<PetItem>>(
        sortPetsByRarity(petRepository.cachedPetList?.pets.orEmpty())
    )
    val petList: StateFlow<List<PetItem>> = _petList.asStateFlow()

    private val _player = MutableStateFlow<Player?>(playerRepository.cachedMemoryPlayer)
    val player: StateFlow<Player?> = _player.asStateFlow()

    private val _isInitialHydrated = MutableStateFlow(
        petRepository.hasLoadedActivePet || petRepository.cachedPetList != null
    )
    val isInitialHydrated: StateFlow<Boolean> = _isInitialHydrated.asStateFlow()

    private val _foodBag = MutableStateFlow(
        shopRepository.cachedInventory.orEmpty().filter {
            it.quantity > 0 && (it.itemType == "pet_food" || it.affectionBoost > 0)
        }
    )
    val foodBag: StateFlow<List<InventoryItem>> = _foodBag.asStateFlow()

    private val _foodCatalog = MutableStateFlow(
        shopRepository.cachedCatalog.orEmpty().filter {
            it.category == "pet_food" || it.affectionBoost > 0
        }
    )
    val foodCatalog: StateFlow<List<ShopItem>> = _foodCatalog.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _loadError = MutableStateFlow<String?>(null)
    val loadError: StateFlow<String?> = _loadError.asStateFlow()

    private val _isFeeding = MutableStateFlow(false)
    val isFeeding: StateFlow<Boolean> = _isFeeding.asStateFlow()

    private val _blackjackState = MutableStateFlow<BlackjackStateResponse?>(null)
    val blackjackState: StateFlow<BlackjackStateResponse?> = _blackjackState.asStateFlow()

    private val _isBlackjackBusy = MutableStateFlow(false)
    val isBlackjackBusy: StateFlow<Boolean> = _isBlackjackBusy.asStateFlow()

    private val _treasureDiveState = MutableStateFlow<LocalTreasureDiveUiState?>(null)
    val treasureDiveState: StateFlow<LocalTreasureDiveUiState?> = _treasureDiveState.asStateFlow()

    private val _isTreasureDiveBusy = MutableStateFlow(false)
    val isTreasureDiveBusy: StateFlow<Boolean> = _isTreasureDiveBusy.asStateFlow()

    private val _actionFeedback = MutableSharedFlow<String>()
    val actionFeedback: SharedFlow<String> = _actionFeedback.asSharedFlow()

    private val _reactionEvent = MutableSharedFlow<String>()
    val reactionEvent: SharedFlow<String> = _reactionEvent.asSharedFlow()

    private val miniGameSettleMutex = Mutex()
    private var pendingMiniGameSettles: Int = 0
    private var treasureDiveTransitionJob: Job? = null
    private var activeBjRoundId: String? = null
    private var localBjDeck: MutableList<String> = mutableListOf()
    private var localBjPlayerCards: MutableList<String> = mutableListOf()
    private var localBjDealerCards: MutableList<String> = mutableListOf()

    init {
        viewModelScope.launch {
            playerRepository.observeLocalPlayer().collect { localPlayer ->
                if (localPlayer != null) {
                    _player.value = localPlayer
                }
            }
        }
    }

    fun loadPetData() {
        viewModelScope.launch {
            _isLoading.value = !_isInitialHydrated.value
            launch { refreshPlayerProfile() }
            launch { loadFoodBag() }
            when (val res = petRepository.getPets()) {
                is Resource.Success -> {
                    _loadError.value = null
                    val list = sortPetsByRarity(res.data.pets)
                    _petList.value = list
                    _activePet.value = res.data.activePet ?: list.firstOrNull { it.isActive }
                    _isInitialHydrated.value = true
                }
                is Resource.Error -> {
                    _isInitialHydrated.value = true
                    if (_activePet.value == null && _petList.value.isEmpty()) {
                        _loadError.value = res.message
                    } else {
                        _actionFeedback.emit(res.message)
                    }
                }
                Resource.Loading -> {}
            }
            _isLoading.value = false
        }
    }

    fun loadFoodBag() {
        viewModelScope.launch {
            shopRepository.getInventory().onSuccess { items ->
                _foodBag.value = items.filter {
                    it.quantity > 0 && (it.itemType == "pet_food" || it.affectionBoost > 0)
                }
            }
            if (_foodCatalog.value.isEmpty()) {
                shopRepository.getCatalog().onSuccess { catalog ->
                    _foodCatalog.value = catalog.filter {
                        it.category == "pet_food" || it.affectionBoost > 0
                    }
                }
            }
        }
    }

    private suspend fun refreshPlayerProfile() {
        when (val res = playerRepository.fetchProfile()) {
            is PlayerRepository.ProfileResult.Fresh -> _player.value = res.player
            is PlayerRepository.ProfileResult.Cached -> _player.value = res.player
            else -> {}
        }
    }

    fun equipPet(petId: Int) {
        viewModelScope.launch {
            _isLoading.value = true
            when (val res = petRepository.equipPet(petId)) {
                is Resource.Success -> {
                    _activePet.value = res.data
                    _petList.value = sortPetsByRarity(
                        _petList.value.map { it.copy(isActive = (it.id == petId)) }
                    )
                    _actionFeedback.emit("Equipped ${res.data.name} as active companion!")
                }
                is Resource.Error -> {
                    _actionFeedback.emit(res.message)
                }
                Resource.Loading -> {}
            }
            _isLoading.value = false
        }
    }

    fun resetTreasureDive() {
        treasureDiveTransitionJob?.cancel()
        treasureDiveTransitionJob = null
        _isTreasureDiveBusy.value = false
        _treasureDiveState.value = null
    }

    fun onTreasureDiveSheetDismissed() {
        val current = _treasureDiveState.value
        val isActiveRound = current != null &&
            current.phase in setOf(DivePhase.IDLE, DivePhase.REVEAL_SAFE, DivePhase.CLOSING)
        if (current != null && isActiveRound && current.clearedFloors >= 1) {
            cashoutTreasureDive()
        }
        resetTreasureDive()
    }

    fun startTreasureDive() {
        val pet = _activePet.value ?: run {
            viewModelScope.launch {
                _actionFeedback.emit("You must have an active pet equipped to play mini-games!")
            }
            return
        }
        val coins = _player.value?.stats?.coins ?: playerRepository.cachedMemoryPlayer?.stats?.coins ?: 0
        if (coins < 10) {
            viewModelScope.launch {
                _actionFeedback.emit("Need 10 Coins to enter Dragon's Treasure Dive!")
            }
            return
        }

        treasureDiveTransitionJob?.cancel()
        treasureDiveTransitionJob = null
        _isTreasureDiveBusy.value = false

        val roundId = UUID.randomUUID().toString().replace("-", "").take(24)
        val traps = List(4) { Random.nextInt(3) }
        val (firstCoins, firstAff) = treasureDiveRewardForFloor(1)

        _treasureDiveState.value = LocalTreasureDiveUiState(
            roundId = roundId,
            phase = DivePhase.IDLE,
            floor = 1,
            preBetCoins = coins,
            clearedFloors = 0,
            trapIndices = traps,
            pickedChests = emptyList(),
            currentPayoutCoins = 0,
            currentAffectionReward = 0f,
            nextPayoutCoins = firstCoins,
            nextAffectionReward = firstAff,
            remainingCoins = coins - 10,
            affectionDelta = 0f,
            currentAffection = pet.affection,
            message = "Floor 1: Pick a chest! 2 hold treasure, 1 hides a dragon trap.",
        )
    }

    fun pickTreasureChest(chestIndex: Int, reducedMotion: Boolean = false) {
        val current = _treasureDiveState.value ?: return
        val pet = _activePet.value ?: return
        if (current.phase != DivePhase.IDLE || chestIndex !in 0..2) return

        val currentFloor = current.floor
        val currentTrap = current.trapIndices.getOrElse(currentFloor - 1) { 0 }
        val newPicks = current.pickedChests + chestIndex

        if (chestIndex == currentTrap) {
            val finalCoins = (current.preBetCoins - 10).coerceAtLeast(0)
            val newAffection = ((pet.affection - 5f).coerceIn(0f, 100f) * 10f).toInt() / 10f

            updateActiveAffectionState(newAffection)
            petRepository.updateActivePetAffectionLocal(newAffection)

            _treasureDiveState.value = current.copy(
                phase = DivePhase.TRAPPED,
                pickedChests = newPicks,
                pickedChestIndex = chestIndex,
                revealedTrapIndex = currentTrap,
                currentPayoutCoins = 0,
                currentAffectionReward = 0f,
                nextPayoutCoins = 0,
                nextAffectionReward = 0f,
                remainingCoins = finalCoins,
                affectionDelta = -5f,
                currentAffection = newAffection,
                lastFloorRewardText = null,
                message = "Ambush on Floor $currentFloor! Lost 10 Coins & ${pet.name} got startled (-5 Affection).",
            )

            viewModelScope.launch {
                playerRepository.applyLocalStatsPatch(coins = finalCoins)
                playerRepository.cachedMemoryPlayer?.let { _player.value = it }
                _reactionEvent.emit("💥 Trap sprung! Better luck next dive!")
                settleLocalTreasureDiveAsync(
                    roundId = current.roundId,
                    trapIndices = current.trapIndices,
                    pickedChests = newPicks,
                    outcome = "trapped",
                )
            }
            return
        }

        val cleared = currentFloor
        val (payoutCoins, payoutAff) = treasureDiveRewardForFloor(cleared)
        if (cleared >= current.maxFloors) {
            val netProfit = payoutCoins - current.stakeCoins
            val finalCoins = (current.preBetCoins + netProfit).coerceAtLeast(0)
            val newAffection = ((pet.affection + payoutAff).coerceIn(0f, 100f) * 10f).toInt() / 10f

            updateActiveAffectionState(newAffection)
            petRepository.updateActivePetAffectionLocal(newAffection)

            _treasureDiveState.value = current.copy(
                phase = DivePhase.JACKPOT,
                floor = cleared,
                clearedFloors = cleared,
                pickedChests = newPicks,
                pickedChestIndex = chestIndex,
                revealedTrapIndex = currentTrap,
                currentPayoutCoins = payoutCoins,
                currentAffectionReward = payoutAff,
                nextPayoutCoins = payoutCoins,
                nextAffectionReward = payoutAff,
                remainingCoins = finalCoins,
                affectionDelta = payoutAff,
                currentAffection = newAffection,
                lastFloorRewardText = "+$payoutCoins 🪙 · +${payoutAff.toInt()} ❤️",
                message = "DRAGON JACKPOT! Cleared all ${current.maxFloors} floors: +$payoutCoins Coins & +${payoutAff.toInt()} Affection!",
            )

            viewModelScope.launch {
                playerRepository.applyLocalStatsPatch(coins = finalCoins)
                playerRepository.cachedMemoryPlayer?.let { _player.value = it }
                _reactionEvent.emit("👑 DRAGON JACKPOT! +$netProfit 🪙 & +${payoutAff.toInt()} ❤️!")
                settleLocalTreasureDiveAsync(
                    roundId = current.roundId,
                    trapIndices = current.trapIndices,
                    pickedChests = newPicks,
                    outcome = "jackpot",
                )
            }
            return
        }

        val nextFloor = cleared + 1
        val (nextCoins, nextAff) = treasureDiveRewardForFloor(nextFloor)
        _treasureDiveState.value = current.copy(
            phase = DivePhase.REVEAL_SAFE,
            floor = currentFloor,
            clearedFloors = cleared,
            pickedChests = newPicks,
            pickedChestIndex = chestIndex,
            revealedTrapIndex = currentTrap,
            currentPayoutCoins = payoutCoins,
            currentAffectionReward = payoutAff,
            nextPayoutCoins = nextCoins,
            nextAffectionReward = nextAff,
            lastFloorRewardText = "+$payoutCoins 🪙 · +${payoutAff.toInt()} ❤️",
            message = "Floor $cleared clear! Safe chest held +$payoutCoins 🪙 & +${payoutAff.toInt()} ❤️!",
        )

        treasureDiveTransitionJob?.cancel()
        treasureDiveTransitionJob = viewModelScope.launch {
            delay(if (reducedMotion) 550L else 850L)
            val revealing = _treasureDiveState.value
            if (revealing == null || revealing.roundId != current.roundId || revealing.phase != DivePhase.REVEAL_SAFE) {
                return@launch
            }
            _treasureDiveState.value = revealing.copy(
                phase = DivePhase.CLOSING,
                lastFloorRewardText = null,
            )
            delay(if (reducedMotion) 80L else 220L)
            val closing = _treasureDiveState.value
            if (closing == null || closing.roundId != current.roundId || closing.phase != DivePhase.CLOSING) {
                return@launch
            }
            _treasureDiveState.value = closing.copy(
                phase = DivePhase.IDLE,
                floor = nextFloor,
                pickedChestIndex = null,
                revealedTrapIndex = null,
                lastFloorRewardText = null,
                message = "Floor $nextFloor: Bank $payoutCoins 🪙 & +${payoutAff.toInt()} ❤️ now, or brave Chests!",
            )
        }
    }

    fun cashoutTreasureDive() {
        val current = _treasureDiveState.value ?: return
        val pet = _activePet.value ?: return
        if (current.clearedFloors < 1) return
        if (current.phase !in setOf(DivePhase.IDLE, DivePhase.REVEAL_SAFE, DivePhase.CLOSING)) return

        treasureDiveTransitionJob?.cancel()
        treasureDiveTransitionJob = null

        val cleared = current.clearedFloors
        val (payoutCoins, payoutAff) = treasureDiveRewardForFloor(cleared)
        val netProfit = payoutCoins - current.stakeCoins
        val finalCoins = (current.preBetCoins + netProfit).coerceAtLeast(0)
        val newAffection = ((pet.affection + payoutAff).coerceIn(0f, 100f) * 10f).toInt() / 10f

        updateActiveAffectionState(newAffection)
        petRepository.updateActivePetAffectionLocal(newAffection)

        val lastTrap = current.trapIndices.getOrElse(cleared - 1) { 0 }
        val lastPick = current.pickedChests.lastOrNull()
        _treasureDiveState.value = current.copy(
            phase = DivePhase.CASHED_OUT,
            floor = cleared,
            pickedChestIndex = lastPick,
            revealedTrapIndex = lastTrap,
            currentPayoutCoins = payoutCoins,
            currentAffectionReward = payoutAff,
            remainingCoins = finalCoins,
            affectionDelta = payoutAff,
            currentAffection = newAffection,
            lastFloorRewardText = null,
            message = "Escaped safely from Floor $cleared! Collected $payoutCoins Coins (+${payoutAff.toInt()} Affection).",
        )

        viewModelScope.launch {
            playerRepository.applyLocalStatsPatch(coins = finalCoins)
            playerRepository.cachedMemoryPlayer?.let { _player.value = it }
            _reactionEvent.emit("💰 Escaped with +$netProfit 🪙 & +${payoutAff.toInt()} ❤️!")
            settleLocalTreasureDiveAsync(
                roundId = current.roundId,
                trapIndices = current.trapIndices,
                pickedChests = current.pickedChests,
                outcome = "cashed_out",
            )
        }
    }

    private suspend fun settleLocalTreasureDiveAsync(
        roundId: String,
        trapIndices: List<Int>,
        pickedChests: List<Int>,
        outcome: String,
    ) {
        pendingMiniGameSettles++
        try {
            miniGameSettleMutex.withLock {
                val res = petRepository.settleTreasureDive(
                    TreasureDiveSettleRequest(
                        roundId = roundId,
                        trapIndices = trapIndices,
                        pickedChests = pickedChests,
                        outcome = outcome,
                    )
                )
                if (res is Resource.Success && pendingMiniGameSettles <= 1) {
                    val settled: TreasureDiveStateResponse = res.data
                    updateActiveAffectionState(settled.currentAffection)
                    playerRepository.applyLocalStatsPatch(coins = settled.remainingCoins)
                    playerRepository.cachedMemoryPlayer?.let { _player.value = it }
                    val ui = _treasureDiveState.value
                    if (ui != null && ui.roundId == roundId &&
                        ui.phase in setOf(DivePhase.TRAPPED, DivePhase.CASHED_OUT, DivePhase.JACKPOT)
                    ) {
                        _treasureDiveState.value = ui.copy(
                            remainingCoins = settled.remainingCoins,
                            currentAffection = settled.currentAffection,
                        )
                    }
                } else if (res is Resource.Error) {
                    _actionFeedback.emit(res.message)
                    refreshPlayerProfile()
                }
            }
        } finally {
            pendingMiniGameSettles = (pendingMiniGameSettles - 1).coerceAtLeast(0)
        }
    }

    private fun treasureDiveRewardForFloor(floor: Int): Pair<Int, Float> = when (floor) {
        1 -> 12 to 6f
        2 -> 22 to 14f
        3 -> 38 to 24f
        else -> 65 to 40f
    }

    fun startBlackjack() {
        val pet = _activePet.value ?: run {
            viewModelScope.launch {
                _actionFeedback.emit("You must have an active pet equipped to play mini-games!")
            }
            return
        }
        val coins = _player.value?.stats?.coins ?: playerRepository.cachedMemoryPlayer?.stats?.coins ?: 0
        if (coins < 5) {
            viewModelScope.launch {
                _actionFeedback.emit("Need 5 Coins to play Blackjack!")
            }
            return
        }

        val deck = buildShuffledDeck()
        val pCards = mutableListOf(deck.removeAt(deck.lastIndex), deck.removeAt(deck.lastIndex))
        val dCards = mutableListOf(deck.removeAt(deck.lastIndex), deck.removeAt(deck.lastIndex))
        val roundId = UUID.randomUUID().toString().replace("-", "").take(24)

        localBjDeck = deck
        localBjPlayerCards = pCards
        localBjDealerCards = dCards
        activeBjRoundId = roundId

        val pScore = handScore(pCards)
        if (pScore == 21) {
            while (handScore(localBjDealerCards) < 17 && localBjDeck.isNotEmpty()) {
                localBjDealerCards.add(localBjDeck.removeAt(localBjDeck.lastIndex))
            }
            viewModelScope.launch {
                finishLocalBlackjack(roundId, pet, localBjPlayerCards.toList(), localBjDealerCards.toList())
            }
            return
        }

        _blackjackState.value = BlackjackStateResponse(
            gameToken = roundId,
            status = "playing",
            playerCards = pCards.toList(),
            dealerCards = listOf(dCards[0], "??"),
            playerScore = pScore,
            dealerScore = handScore(listOf(dCards[0])),
            betCoins = 5,
            coinsDelta = -5,
            remainingCoins = coins - 5,
            affectionGained = 0f,
            currentAffection = pet.affection,
            message = "Your turn! Hit or Stand against ${pet.name}.",
        )
    }

    fun hitBlackjack() {
        val current = _blackjackState.value ?: return
        val roundId = activeBjRoundId ?: return
        val pet = _activePet.value ?: return
        if (current.status != "playing" || localBjDeck.isEmpty()) return

        localBjPlayerCards.add(localBjDeck.removeAt(localBjDeck.lastIndex))
        val pScore = handScore(localBjPlayerCards)
        if (pScore > 21) {
            viewModelScope.launch {
                finishLocalBlackjack(roundId, pet, localBjPlayerCards.toList(), localBjDealerCards.toList())
            }
            return
        }
        if (pScore == 21) {
            while (handScore(localBjDealerCards) < 17 && localBjDeck.isNotEmpty()) {
                localBjDealerCards.add(localBjDeck.removeAt(localBjDeck.lastIndex))
            }
            viewModelScope.launch {
                finishLocalBlackjack(roundId, pet, localBjPlayerCards.toList(), localBjDealerCards.toList())
            }
            return
        }

        val currentCoins = _player.value?.stats?.coins ?: playerRepository.cachedMemoryPlayer?.stats?.coins ?: 5
        _blackjackState.value = BlackjackStateResponse(
            gameToken = roundId,
            status = "playing",
            playerCards = localBjPlayerCards.toList(),
            dealerCards = listOf(localBjDealerCards[0], "??"),
            playerScore = pScore,
            dealerScore = handScore(listOf(localBjDealerCards[0])),
            betCoins = 5,
            coinsDelta = -5,
            remainingCoins = (currentCoins - 5).coerceAtLeast(0),
            affectionGained = 0f,
            currentAffection = pet.affection,
            message = "Drew a card! Hit again or Stand?",
        )
    }

    fun standBlackjack() {
        val current = _blackjackState.value ?: return
        val roundId = activeBjRoundId ?: return
        val pet = _activePet.value ?: return
        if (current.status != "playing") return

        while (handScore(localBjDealerCards) < 17 && localBjDeck.isNotEmpty()) {
            localBjDealerCards.add(localBjDeck.removeAt(localBjDeck.lastIndex))
        }
        viewModelScope.launch {
            finishLocalBlackjack(roundId, pet, localBjPlayerCards.toList(), localBjDealerCards.toList())
        }
    }

    fun resetBlackjack() {
        activeBjRoundId = null
        localBjDeck.clear()
        localBjPlayerCards.clear()
        localBjDealerCards.clear()
        _isBlackjackBusy.value = false
        _blackjackState.value = null
    }

    private suspend fun finishLocalBlackjack(
        roundId: String,
        pet: PetItem,
        playerCards: List<String>,
        dealerCards: List<String>,
    ) {
        activeBjRoundId = null
        localBjDeck.clear()

        val pScore = handScore(playerCards)
        val dScore = handScore(dealerCards)
        val roundStatus: String
        val coinsDelta: Int
        val affectionGained: Float
        val msg: String

        when {
            pScore > 21 -> {
                roundStatus = "player_bust"
                coinsDelta = -5
                affectionGained = 1f
                msg = "Bust ($pScore)! Lost 5 Coins. ${pet.name} cheered you on (+1 Affection)."
            }
            dScore > 21 || pScore > dScore -> {
                roundStatus = "player_win"
                coinsDelta = 5
                affectionGained = 8f
                msg = if (dScore <= 21) {
                    "You win ($pScore vs $dScore)! +5 Coins & +8 Affection!"
                } else {
                    "${pet.name} busted ($dScore)! +5 Coins & +8 Affection!"
                }
            }
            pScore == dScore -> {
                roundStatus = "push"
                coinsDelta = 0
                affectionGained = 3f
                msg = "Push ($pScore vs $dScore)! Your 5 Coins were returned (+3 Affection)."
            }
            else -> {
                roundStatus = "pet_win"
                coinsDelta = -5
                affectionGained = 1f
                msg = "${pet.name} wins ($dScore vs $pScore)! Lost 5 Coins (+1 Affection)."
            }
        }

        val preBetCoins = _player.value?.stats?.coins ?: playerRepository.cachedMemoryPlayer?.stats?.coins ?: 5
        val finalCoins = (preBetCoins + coinsDelta).coerceAtLeast(0)
        val newAffection = ((pet.affection + affectionGained).coerceIn(0f, 100f) * 10f).toInt() / 10f

        updateActiveAffectionState(newAffection)
        petRepository.updateActivePetAffectionLocal(newAffection)
        playerRepository.applyLocalStatsPatch(coins = finalCoins)
        playerRepository.cachedMemoryPlayer?.let { _player.value = it }

        _blackjackState.value = BlackjackStateResponse(
            gameToken = null,
            status = roundStatus,
            playerCards = playerCards,
            dealerCards = dealerCards,
            playerScore = pScore,
            dealerScore = dScore,
            betCoins = 5,
            coinsDelta = coinsDelta,
            remainingCoins = finalCoins,
            affectionGained = affectionGained,
            currentAffection = newAffection,
            message = msg,
        )

        when (roundStatus) {
            "player_win" -> _reactionEvent.emit("🃏 21! You beat your companion! +5 🪙 & +${affectionGained.toInt()} ❤️!")
            "push" -> _reactionEvent.emit("🤝 Push! 5 🪙 refunded & +${affectionGained.toInt()} ❤️!")
            "pet_win", "player_bust" -> _reactionEvent.emit("🐾 Companion takes the round! +${affectionGained.toInt()} ❤️")
        }

        // Verify and persist completed hand once on backend
        pendingMiniGameSettles++
        try {
            miniGameSettleMutex.withLock {
                val res = petRepository.settleBlackjack(
                    BlackjackSettleRequest(
                        roundId = roundId,
                        playerCards = playerCards,
                        dealerCards = dealerCards,
                        outcome = roundStatus,
                    )
                )
                if (res is Resource.Success && pendingMiniGameSettles <= 1) {
                    val settled = res.data
                    if (activeBjRoundId == null && _blackjackState.value != null) {
                        _blackjackState.value = settled
                    }
                    updateActiveAffectionState(settled.currentAffection)
                    playerRepository.applyLocalStatsPatch(coins = settled.remainingCoins)
                    playerRepository.cachedMemoryPlayer?.let { _player.value = it }
                } else if (res is Resource.Error) {
                    _actionFeedback.emit(res.message)
                    refreshPlayerProfile()
                }
            }
        } finally {
            pendingMiniGameSettles = (pendingMiniGameSettles - 1).coerceAtLeast(0)
        }
    }

    private fun buildShuffledDeck(): MutableList<String> {
        val ranks = listOf("A", "2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K")
        val suits = listOf("♠", "♥", "♦", "♣")
        val deck = mutableListOf<String>()
        for (rank in ranks) {
            for (suit in suits) {
                deck.add("$rank$suit")
            }
        }
        deck.shuffle(Random)
        return deck
    }

    private fun handScore(cards: List<String>): Int {
        var total = 0
        var aces = 0
        for (card in cards) {
            val rank = card.dropLast(1)
            when (rank) {
                "A" -> {
                    aces++
                    total += 11
                }
                "K", "Q", "J" -> total += 10
                else -> total += rank.toIntOrNull() ?: 0
            }
        }
        while (total > 21 && aces > 0) {
            total -= 10
            aces--
        }
        return total
    }

    private fun updateActiveAffectionState(newAffection: Float) {
        val activeId = _activePet.value?.id
        _activePet.value = _activePet.value?.copy(affection = newAffection)
        _petList.value = sortPetsByRarity(
            _petList.value.map {
                if (it.id == activeId) it.copy(affection = newAffection) else it
            }
        )
    }

    fun feedPet(foodId: String? = null) {
        if (_isFeeding.value) return
        val pet = _activePet.value ?: return
        if (pet.affection >= 100f) {
            viewModelScope.launch {
                _actionFeedback.emit("❤️ ${pet.name}'s affection is already at 100%!")
            }
            return
        }
        viewModelScope.launch {
            _isFeeding.value = true
            try {
                when (val res = petRepository.feedPet(foodId)) {
                    is Resource.Success -> {
                        val response = res.data
                        _actionFeedback.emit(response.message)
                        val reactionMsg = if (response.hpHealed > 0) {
                            "😋 好吃! Delicious! +${response.affectionGained.toInt()} ❤️ & +${response.hpHealed} HP!"
                        } else {
                            "😋 好吃! Delicious! +${response.affectionGained.toInt()} ❤️ Affection!"
                        }
                        _reactionEvent.emit(reactionMsg)
                        updateActiveAffectionState(response.currentAffection)
                        when {
                            foodId != null && foodId != "quick_snack" -> {
                                _foodBag.value = _foodBag.value.mapNotNull { item ->
                                    if (item.itemId != foodId) {
                                        item
                                    } else if (item.quantity > 1) {
                                        item.copy(quantity = item.quantity - 1)
                                    } else {
                                        null
                                    }
                                }
                                shopRepository.decrementItemQuantityLocal(foodId)
                            }
                            foodId == "quick_snack" -> {
                                val currentCoins = _player.value?.stats?.coins
                                if (currentCoins != null) {
                                    playerRepository.applyLocalStatsPatch(
                                        coins = (currentCoins - 15).coerceAtLeast(0),
                                        hp = response.currentPlayerHp,
                                    )
                                }
                            }
                            else -> {
                                launch { loadFoodBag() }
                                launch { refreshPlayerProfile() }
                            }
                        }
                        if (foodId != "quick_snack") {
                            playerRepository.applyLocalStatsPatch(hp = response.currentPlayerHp)
                        }
                    }
                    is Resource.Error -> {
                        _actionFeedback.emit(res.message)
                    }
                    Resource.Loading -> {}
                }
            } finally {
                _isFeeding.value = false
            }
        }
    }

    companion object {
        fun rarityRank(rarity: String): Int = when (rarity.lowercase()) {
            "secret" -> 5
            "legendary" -> 4
            "epic" -> 3
            "rare" -> 2
            else -> 1
        }

        fun sortPetsByRarity(pets: List<PetItem>): List<PetItem> {
            return pets.sortedWith(
                compareByDescending<PetItem> { rarityRank(it.rarity) }
                    .thenByDescending { it.isActive }
                    .thenByDescending { it.affection }
                    .thenBy { it.id }
            )
        }

        fun factory(
            petRepository: PetRepository,
            shopRepository: ShopRepository,
            playerRepository: PlayerRepository,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer { PetViewModel(petRepository, shopRepository, playerRepository) }
        }
    }
}
