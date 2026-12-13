package com.faldo.hsk_quest.ui.home

import android.animation.ObjectAnimator
import android.content.res.ColorStateList
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.DailyStatusResponse
import com.faldo.hsk_quest.data.model.InventoryItem
import com.faldo.hsk_quest.data.model.PetItem
import com.faldo.hsk_quest.data.model.Player
import com.faldo.hsk_quest.databinding.FragmentHomeModernBinding
import com.faldo.hsk_quest.engine.PetBuffCatalog
import com.faldo.hsk_quest.engine.XpCalculator
import com.faldo.hsk_quest.ui.theme.ModernMotion.animateModernEntrance
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ModernMotion.startModernFloat
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.util.AvatarLoader
import com.faldo.hsk_quest.util.Sfx
import com.faldo.hsk_quest.util.SpriteAnimator
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.readableError
import com.faldo.hsk_quest.util.showHqToast
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * Dedicated controller for the Mochy-inspired editorial Home screen in Modern theme.
 * Shares [HomeViewModel] and bottom-sheet inventory state with [HomeFragment] while using
 * an independent ViewBinding ([FragmentHomeModernBinding]) with zero Legacy grid structure.
 */
class ModernHomeController(
    private val fragment: HomeFragment,
    private val binding: FragmentHomeModernBinding,
    private val viewModel: HomeViewModel,
    private val onOpenInventory: () -> Unit,
    private val onPlayerUpdated: () -> Unit,
) {

    private var petAnimator: SpriteAnimator? = null
    private var floatAnimator: ObjectAnimator? = null
    private var hasPlayedEntranceAnim: Boolean = false
    private var lastRenderedPlayer: Player? = null
    private var lastActivePet: PetItem? = null

    private fun pixelScenes(): List<com.faldo.hsk_quest.ui.theme.PixelSceneBackdropView> = listOf(
        binding.pixelSceneDictionary,
        binding.pixelSceneLens,
        binding.pixelSceneSanctuary,
        binding.pixelSceneQuests,
        binding.pixelSceneGacha,
        binding.pixelSceneShop,
        binding.pixelSceneSatchel,
        binding.pixelSceneLeague,
    )

    fun setup() {
        val container = fragment.appContainer
        val settings = container.engineSettingsManager

        binding.scrollHomeModern.applyModernFloatingDockPadding()
        binding.tvModernGreetingEyebrow.text = timeGreeting()

        listOf(
            binding.btnHomeBell,
            binding.btnHomeSettings,
            binding.btnHomeProfile,
            binding.tvModernLevelLeague,
            binding.pillModernGems,
            binding.pillModernCoins,
            binding.cardModernVitality,
            binding.btnModernHeal,
            binding.btnModernGuideDismiss,
            binding.stageModernCompanion,
            binding.btnModernContinue,
            binding.btnModernClaimDaily,
            binding.cardModernDictionary,
            binding.cardModernLens,
            binding.cardModernTranslator,
            binding.tileModernSanctuary,
            binding.tileModernQuests,
            binding.tileModernGacha,
            binding.tileModernShop,
            binding.tileModernBag,
            binding.tileModernLeague,
            binding.btnHomeModernRetry,
        ).forEach { it.attachSpringPress(settings) }

        binding.btnHomeBell.setOnClickListener {
            navigateWithModernMotion(R.id.notificationsFragment)
        }
        binding.btnHomeSettings.setOnClickListener {
            navigateWithModernMotion(R.id.settingsFragment)
        }
        binding.btnHomeProfile.setOnClickListener {
            navigateWithModernMotion(R.id.characterFragment)
        }
        binding.tvModernLevelLeague.setOnClickListener {
            navigateWithModernMotion(R.id.characterFragment)
        }
        binding.pillModernGems.setOnClickListener {
            navigateWithModernMotion(R.id.gachaFragment)
        }
        binding.pillModernCoins.setOnClickListener {
            navigateWithModernMotion(R.id.shopFragment)
        }
        binding.cardModernVitality.setOnClickListener {
            onOpenInventory()
        }
        binding.btnModernHeal.setOnClickListener {
            onOpenInventory()
        }
        binding.btnModernGuideDismiss.setOnClickListener {
            settings.setModernHomeGuideDismissed(true)
        }
        binding.btnHomeModernRetry.setOnClickListener {
            viewModel.refresh()
        }
        binding.btnModernContinue.setOnClickListener {
            navigateWithModernMotion(R.id.worldMapFragment)
        }
        binding.btnModernClaimDaily.setOnClickListener {
            container.soundPlayer.play(Sfx.COIN)
            viewModel.claimDaily()
        }
        binding.cardModernDictionary.setOnClickListener {
            navigateWithModernMotion(R.id.practiceFragment)
        }
        binding.cardModernLens.setOnClickListener {
            navigateWithModernMotion(R.id.cameraOcrFragment)
        }
        binding.cardModernTranslator.setOnClickListener {
            navigateWithModernMotion(R.id.translatorFragment)
        }
        binding.tileModernSanctuary.setOnClickListener {
            navigateToPetOrGacha()
        }
        binding.stageModernCompanion.setOnClickListener {
            when (viewModel.petState.value) {
                HomeViewModel.PetState.Loading -> Unit
                is HomeViewModel.PetState.Error -> viewModel.retryPetLoad()
                is HomeViewModel.PetState.Loaded -> navigateToPetOrGacha()
            }
        }
        binding.tileModernQuests.setOnClickListener {
            navigateWithModernMotion(R.id.questFragment)
        }
        binding.tileModernGacha.setOnClickListener {
            navigateWithModernMotion(R.id.gachaFragment)
        }
        binding.tileModernShop.setOnClickListener {
            navigateWithModernMotion(R.id.shopFragment)
        }
        binding.tileModernBag.setOnClickListener {
            onOpenInventory()
        }
        binding.tileModernLeague.setOnClickListener {
            navigateWithModernMotion(R.id.leaderboardFragment)
        }

        fragment.viewLifecycleOwner.lifecycleScope.launch {
            fragment.viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect(::renderState) }
                launch { viewModel.dailyStatus.collect(::renderDaily) }
                launch { viewModel.petState.collect(::renderPetState) }
                launch { viewModel.inventoryItems.collect(::renderInventorySummary) }
                launch {
                    viewModel.isClaimingDaily.collect { claiming ->
                        binding.btnModernClaimDaily.isEnabled = !claiming
                    }
                }
                launch {
                    viewModel.homeMessage.collect { msg ->
                        fragment.showHqToast(msg)
                    }
                }
                launch {
                    container.ambientMoodStore.palette.collect { palette ->
                        val haloTint = ColorUtils.setAlphaComponent(palette.accentColor, 170)
                        binding.viewModernSpriteHalo.backgroundTintList = ColorStateList.valueOf(haloTint)
                        binding.btnModernContinue.backgroundTintList = ColorStateList.valueOf(palette.accentColor)
                        binding.progressModernXp.setIndicatorColor(palette.accentColor)
                    }
                }
                launch {
                    val uname = container.tokenManager.getUsername() ?: "guest"
                    container.appNotificationDao.observeUnreadCount(uname).collect { unread ->
                        binding.viewHomeBellDot.visibility = if (unread > 0) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    settings.modernHomeGuideDismissed.collect { dismissed ->
                        binding.cardModernGuide.visibility = if (dismissed) View.GONE else View.VISIBLE
                    }
                }
                launch {
                    settings.reducedMotionEnabled.collect { reduced ->
                        pixelScenes().forEach { it.reducedMotion = reduced }
                    }
                }
            }
        }
    }

    private fun navigateToPetOrGacha() {
        val loaded = viewModel.petState.value as? HomeViewModel.PetState.Loaded
        val target = if (loaded?.pet != null) R.id.petFragment else R.id.gachaFragment
        navigateWithModernMotion(target)
    }

    private fun navigateWithModernMotion(destId: Int) {
        val reduced = fragment.appContainer.engineSettingsManager.reducedMotionEnabled.value
        val navOptions = NavOptions.Builder()
            .setLaunchSingleTop(true)
            .setPopUpTo(R.id.homeFragment, false)
            .setEnterAnim(if (reduced) 0 else R.anim.modern_enter)
            .setExitAnim(if (reduced) 0 else R.anim.modern_exit)
            .setPopEnterAnim(if (reduced) 0 else R.anim.modern_pop_enter)
            .setPopExitAnim(if (reduced) 0 else R.anim.modern_pop_exit)
            .build()
        fragment.findNavController().navigate(destId, null, navOptions)
    }

    private fun timeGreeting(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 4..11 -> "Good morning"
            in 12..17 -> "Good afternoon"
            else -> "Good evening"
        }
    }

    private fun renderState(state: HomeViewModel.UiState) {
        when (state) {
            HomeViewModel.UiState.Loading -> {
                binding.layoutHomeModernError.visibility = View.GONE
                binding.layoutHomeModernContent.visibility = View.INVISIBLE
                binding.progressHomeModernLoading.visibility = View.VISIBLE
            }
            is HomeViewModel.UiState.Loaded -> {
                binding.progressHomeModernLoading.visibility = View.GONE
                binding.layoutHomeModernError.visibility = View.GONE
                val wasHidden = binding.layoutHomeModernContent.visibility != View.VISIBLE
                binding.layoutHomeModernContent.visibility = View.VISIBLE
                if (wasHidden || !hasPlayedEntranceAnim) {
                    hasPlayedEntranceAnim = true
                    binding.layoutHomeModernContent.animateModernEntrance(
                        fragment.appContainer.engineSettingsManager
                    )
                }
                bindPlayer(state.player, state.isCached)
            }
            is HomeViewModel.UiState.Error -> {
                binding.progressHomeModernLoading.visibility = View.GONE
                binding.layoutHomeModernContent.visibility = View.GONE
                binding.layoutHomeModernError.visibility = View.VISIBLE
                val errText = fragment.readableError(state.message)
                binding.tvHomeModernErrorMsg.text = errText
                fragment.showHqToast(errText)
            }
            HomeViewModel.UiState.LoggedOut -> {
                binding.progressHomeModernLoading.visibility = View.GONE
                val nav = fragment.findNavController()
                if (nav.currentDestination?.id == R.id.homeFragment) {
                    nav.navigate(R.id.action_home_to_login)
                }
            }
        }
    }

    private fun bindPlayer(player: Player, isCached: Boolean) {
        lastRenderedPlayer = player
        val pet = lastActivePet ?: fragment.appContainer.petRepository.cachedActivePet
        val ctx = fragment.requireContext()
        val s = player.stats
        binding.tvModernUsername.text = player.username
        AvatarLoader.loadAvatar(
            imageView = binding.ivHomeProfileAvatar,
            fallbackView = binding.ivHomeProfileFallback,
            avatarUrl = player.avatarUrl,
            userId = player.userId,
            fallbackPetType = pet?.petType,
            fallbackPetSpriteKey = pet?.spriteKey,
        )
        val leagueLabel = s.league.replaceFirstChar { it.uppercase() }
        binding.tvModernLevelLeague.text = "Lv. ${s.level} · $leagueLabel"
        binding.tvModernGems.text = "${s.diamonds}"
        binding.tvModernCoins.text = "${s.coins}"

        val maxHp = s.maxHp.coerceAtLeast(1)
        val hpPct = ((s.hp * 100) / maxHp).coerceIn(0, 100)
        val needsHeal = s.hp < maxHp
        val isLowHp = hpPct <= 45

        binding.tvModernHpValue.text = "${s.hp} / ${s.maxHp} HP"
        binding.progressModernHp.setProgressCompat(hpPct, true)

        val hpAccentColor = ContextCompat.getColor(
            ctx,
            when {
                isLowHp -> R.color.modern_crimson
                needsHeal -> R.color.modern_accent_ivory
                else -> R.color.modern_jade
            },
        )
        binding.tvModernHpValue.setTextColor(hpAccentColor)
        binding.progressModernHp.setIndicatorColor(hpAccentColor)
        binding.cardModernVitality.setBackgroundResource(
            if (isLowHp) R.drawable.art_modern_card_vitality_low else R.drawable.art_modern_card_vitality
        )
        binding.btnModernHeal.text = if (needsHeal) "Heal" else "Satchel"
        binding.btnModernHeal.setTextColor(
            if (isLowHp) ContextCompat.getColor(ctx, R.color.modern_crimson)
            else ContextCompat.getColor(ctx, R.color.modern_accent_ivory)
        )
        binding.tvModernHpStatus.text = when {
            isLowHp -> "Low HP — heal from your Satchel before battling"
            needsHeal -> "Tap Heal to restore HP from owned meals"
            else -> "Full vitality · Ready for adventure"
        }

        binding.tvModernOffline.visibility = if (isCached) View.VISIBLE else View.GONE
        binding.progressModernXp.setProgressCompat(XpCalculator.progressPercent(s.level, s.xp), true)
        binding.tvModernXpCaption.text = "${s.xp} / ${s.xpToNextLevel} XP"
        onPlayerUpdated()
    }

    private fun renderPetState(petState: HomeViewModel.PetState) {
        when (petState) {
            HomeViewModel.PetState.Loading -> {
                stopPetAnimators()
                binding.ivModernPetSprite.visibility = View.GONE
                binding.layoutModernNoPet.visibility = View.VISIBLE
                binding.tvModernNoPetLabel.text = "Calling companion..."
                binding.tvModernHeroTitle.text = "HSK Adventure"
                binding.tvModernHeroSubtitle.text = "Preparing your sanctuary"
                binding.tvModernHeroSubtitle.setTextColor(
                    ContextCompat.getColor(fragment.requireContext(), R.color.modern_text_secondary)
                )
                binding.tvTileSanctuarySub.text = "Connecting..."
            }
            is HomeViewModel.PetState.Error -> {
                stopPetAnimators()
                binding.ivModernPetSprite.visibility = View.GONE
                binding.layoutModernNoPet.visibility = View.VISIBLE
                binding.tvModernNoPetLabel.text = "Tap to retry sanctuary"
                binding.tvModernHeroTitle.text = "HSK Adventure"
                binding.tvModernHeroSubtitle.text = "Tap Continue to enter realms"
                binding.tvModernHeroSubtitle.setTextColor(
                    ContextCompat.getColor(fragment.requireContext(), R.color.modern_text_secondary)
                )
                binding.tvTileSanctuarySub.text = "Offline"
            }
            is HomeViewModel.PetState.Loaded -> {
                renderPet(petState.pet)
            }
        }
    }

    private fun renderPet(pet: PetItem?) {
        lastActivePet = pet
        lastRenderedPlayer?.let { player ->
            AvatarLoader.loadAvatar(
                imageView = binding.ivHomeProfileAvatar,
                fallbackView = binding.ivHomeProfileFallback,
                avatarUrl = player.avatarUrl,
                userId = player.userId,
                fallbackPetType = pet?.petType,
                fallbackPetSpriteKey = pet?.spriteKey,
            )
        }
        val ctx = fragment.requireContext()
        if (pet == null) {
            stopPetAnimators()
            binding.ivModernPetSprite.visibility = View.GONE
            binding.layoutModernNoPet.visibility = View.VISIBLE
            binding.tvModernNoPetLabel.text = "Tap to summon a companion"
            binding.tvModernHeroTitle.text = "Begin Your Quest"
            binding.tvModernHeroSubtitle.text = "No companion equipped yet"
            binding.tvModernHeroSubtitle.setTextColor(
                ContextCompat.getColor(ctx, R.color.modern_text_secondary)
            )
            binding.tvTileSanctuarySub.text = "No companion"
            return
        }

        binding.layoutModernNoPet.visibility = View.GONE
        binding.ivModernPetSprite.visibility = View.VISIBLE

        val cleanName = pet.name.substringBefore(" (").ifBlank { pet.name }
        val affVal = pet.affection.toInt().coerceIn(0, 100)
        val spec = PetBuffCatalog.resolveSpec(pet)
        val rarityLabel = pet.rarity.replaceFirstChar { it.uppercase() }

        binding.tvModernHeroTitle.text = cleanName
        if (pet.isSleeping) {
            binding.tvModernHeroSubtitle.text = "$rarityLabel · Resting ($affVal% Bond)"
            binding.tvModernHeroSubtitle.setTextColor(
                ContextCompat.getColor(ctx, R.color.modern_text_secondary)
            )
            binding.tvTileSanctuarySub.text = "Sleeping · $affVal%"
        } else {
            binding.tvModernHeroSubtitle.text = "$affVal% Bond · ${spec.shortBadge}"
            binding.tvModernHeroSubtitle.setTextColor(
                ContextCompat.getColor(ctx, R.color.modern_jade)
            )
            binding.tvTileSanctuarySub.text = "Affection $affVal%"
        }

        val drawableRes = SpriteAnimator.resolvePetDrawable(ctx, pet.petType, pet.spriteKey)
        val moodSampleFrame = SpriteAnimator.extractFrame(ctx, drawableRes, 3, 4, 0, 0)
        fragment.appContainer.ambientMoodStore.updateFromPet(pet.petType, moodSampleFrame)

        stopPetAnimators()
        petAnimator = SpriteAnimator.startAnimation(
            imageView = binding.ivModernPetSprite,
            drawableRes = drawableRes,
            rows = 3,
            cols = 4,
            targetRow = if (pet.isSleeping) 2 else 0,
            frameCount = 4,
            fps = if (pet.isSleeping) 4 else 6,
        )
        floatAnimator = binding.ivModernPetSprite.startModernFloat(
            fragment.appContainer.engineSettingsManager
        )
    }

    private fun renderDaily(status: DailyStatusResponse?) {
        if (status == null || !status.canClaim) {
            binding.cardModernDaily.visibility = View.GONE
            return
        }
        binding.cardModernDaily.visibility = View.VISIBLE
        binding.tvModernDailyTitle.text = "Daily Check-in · Day ${status.streak}"
        binding.tvModernDailyReward.text = "+${status.coinsReward} Coins available"
        binding.btnModernClaimDaily.isEnabled = !viewModel.isClaimingDaily.value
    }

    private fun renderInventorySummary(items: List<InventoryItem>) {
        val valid = items.filter { it.quantity > 0 }
        val total = valid.sumOf { it.quantity }
        binding.tvTileBagSub.text = if (total > 0) "$total items ready" else "Empty satchel"
        onPlayerUpdated()
    }

    private fun stopPetAnimators() {
        floatAnimator?.cancel()
        floatAnimator = null
        petAnimator?.stop()
        petAnimator = null
    }

    fun onResume() {
        viewModel.refresh()
        petAnimator?.start()
        pixelScenes().forEach { it.setHostPaused(false) }
    }

    fun onPause() {
        petAnimator?.stop()
        pixelScenes().forEach { it.setHostPaused(true) }
    }

    fun onDestroyView() {
        stopPetAnimators()
    }
}
