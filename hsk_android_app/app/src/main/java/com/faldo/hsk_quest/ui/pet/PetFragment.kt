package com.faldo.hsk_quest.ui.pet

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.faldo.hsk_quest.MainActivity
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.BlackjackStateResponse
import com.faldo.hsk_quest.data.model.PetItem
import com.faldo.hsk_quest.databinding.FragmentPetBinding
import com.faldo.hsk_quest.databinding.SheetBlackjackGameBinding
import com.faldo.hsk_quest.databinding.SheetPetInventoryBinding
import com.faldo.hsk_quest.databinding.SheetPlayPickerBinding
import com.faldo.hsk_quest.databinding.SheetTreasureDiveBinding
import com.faldo.hsk_quest.engine.PetBuffCatalog
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ModernMotion.startModernFloat
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernSheetChrome
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.rarityCardRes
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrRes
import com.faldo.hsk_quest.util.HapticHelper
import com.faldo.hsk_quest.util.Sfx
import com.faldo.hsk_quest.util.SpriteAnimator
import com.faldo.hsk_quest.util.UiLocaleMapper
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.readableError
import com.faldo.hsk_quest.util.showHqToast
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Companion Pet Sanctuary.
 * Handles Tamagotchi care, multi-frame sprite looping, tap-to-pet reactions,
 * food inventory bag feeding, Rock-Paper-Scissors & Blackjack mini-games,
 * and a rarity-sorted Pet Inventory overlay.
 */
class PetFragment : Fragment() {

    private var _binding: FragmentPetBinding? = null
    private val binding get() = _binding!!

    private val viewModel: PetViewModel by viewModels {
        PetViewModel.factory(
            appContainer.petRepository,
            appContainer.shopRepository,
            appContainer.playerRepository,
        )
    }

    private var inventorySheetAdapter: PetAdapter? = null
    private var inventorySheetCountView: TextView? = null
    private var petInventoryBottomSheet: BottomSheetDialog? = null
    private var spriteAnimator: SpriteAnimator? = null
    private var playPickerBottomSheet: BottomSheetDialog? = null
    private var treasureDiveBottomSheet: BottomSheetDialog? = null
    private var blackjackBottomSheet: BottomSheetDialog? = null
    private var feedBottomSheet: BottomSheetDialog? = null
    private val feedSheetAnimators = mutableListOf<SpriteAnimator>()
    private val tdIdleAnimators = mutableListOf<ObjectAnimator>()
    private var petFloatAnimator: ObjectAnimator? = null
    private var actionAnimJob: Job? = null
    private var isPlayingActionRow: Boolean = false
    private var tapSpeechIndex: Int = 0
    private var bjDealerPetAnimator: SpriteAnimator? = null

    private val tapSpeeches = listOf(
        "✨ 谢谢主人! (Thank you, Master!)",
        "🐉 加油! Let's conquer HSK together!",
        "🍙 好饿呀~ Do you have dumplings?",
        "💖 摸摸头~ Being petted feels great!",
        "🛡️ 我会保护你! I'll guard you in battle!",
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_pet_modern
        } else {
            R.layout.fragment_pet
        }
        val root = inflater.inflate(layoutRes, container, false)
        _binding = FragmentPetBinding.bind(root)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupButtons()
        observeViewModel()
        binding.petRoot.applyModernFloatingDockPadding()
        (activity as? MainActivity)?.attachScrollListener(binding.petRoot)
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadPetData()
    }

    private fun setupButtons() {
        val subScreenNavOptions = androidx.navigation.NavOptions.Builder()
            .setEnterAnim(R.anim.screen_enter)
            .setExitAnim(R.anim.screen_exit)
            .setPopEnterAnim(R.anim.screen_pop_enter)
            .setPopExitAnim(R.anim.screen_pop_exit)
            .build()

        binding.btnGotoGacha.setOnClickListener {
            findNavController().navigate(R.id.gachaFragment, null, subScreenNavOptions)
        }

        binding.btnGoShop.setOnClickListener {
            findNavController().navigate(R.id.shopFragment, null, subScreenNavOptions)
        }

        binding.btnGoGacha.setOnClickListener {
            findNavController().navigate(R.id.gachaFragment, null, subScreenNavOptions)
        }

        binding.btnPetRetry.setOnClickListener {
            viewModel.loadPetData()
        }

        binding.ivPetSprite.setOnClickListener {
            val speech = tapSpeeches[tapSpeechIndex % tapSpeeches.size]
            tapSpeechIndex++
            appContainer.soundPlayer.play(Sfx.CORRECT)
            playPetActionReaction(speech, durationMs = 2200L)
        }

        binding.btnPlayPet.setOnClickListener {
            showPlayPickerSheet()
        }

        binding.btnFeedPet.setOnClickListener {
            showFeedPickerSheet()
        }

        binding.cardPetInventory.setOnClickListener {
            showPetInventorySheet()
        }

        binding.btnOpenPetInventory.setOnClickListener {
            showPetInventorySheet()
        }

        val settings = appContainer.engineSettingsManager
        listOf(
            binding.btnGoShop,
            binding.btnGoGacha,
            binding.btnPlayPet,
            binding.btnFeedPet,
            binding.cardPetInventory,
            binding.btnOpenPetInventory,
            binding.btnGotoGacha,
        ).forEach { it.attachSpringPress(settings) }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.activePet.collect { pet ->
                        updatePetVisibility(pet, viewModel.isInitialHydrated.value, viewModel.loadError.value)
                    }
                }

                launch {
                    viewModel.isInitialHydrated.collect { isHydrated ->
                        updatePetVisibility(viewModel.activePet.value, isHydrated, viewModel.loadError.value)
                    }
                }

                launch {
                    viewModel.loadError.collect { err ->
                        updatePetVisibility(viewModel.activePet.value, viewModel.isInitialHydrated.value, err)
                    }
                }

                launch {
                    viewModel.petList.collect { list ->
                        val count = list.size
                        val countLabel = "$count Spirit${if (count == 1) "" else "s"}"
                        binding.tvRosterCount.text = countLabel
                        val topPet = list.firstOrNull()
                        binding.tvInventorySummary.text = if (topPet != null) {
                            "Highest rarity: ${topPet.rarity.replaceFirstChar { it.uppercase() }} (${topPet.name}) · Tap to equip."
                        } else {
                            "View all owned companions sorted by rarity and swap active buffs."
                        }
                        inventorySheetAdapter?.submitList(list)
                        inventorySheetCountView?.text = countLabel
                    }
                }

                launch {
                    viewModel.player.collect { player ->
                        if (player != null) {
                            if (requireContext().isModernTheme()) {
                                binding.tvPetPlayerHp.text = "${player.stats.hp}/${player.stats.maxHp}"
                                binding.tvPetCoins.text = "%,d".format(player.stats.coins)
                                binding.tvPetDiamonds.text = "%,d".format(player.stats.diamonds)
                            } else {
                                binding.tvPetPlayerHp.text = "❤️ ${player.stats.hp}/${player.stats.maxHp}"
                                binding.tvPetCoins.text = "🪙 %,d".format(player.stats.coins)
                                binding.tvPetDiamonds.text = "💎 %,d".format(player.stats.diamonds)
                            }
                        }
                    }
                }

                launch {
                    viewModel.foodBag.collect { bag ->
                        val totalDishes = bag.sumOf { it.quantity }
                        val isModern = requireContext().isModernTheme()
                        if (totalDishes > 0) {
                            binding.btnFeedPet.text = if (isModern) "Feed ($totalDishes)" else "🦴 Feed ($totalDishes)"
                            binding.tvFoodBagSubtitle.text = if (isModern) {
                                "Treasure Dive or Blackjack · $totalDishes treat(s) ready"
                            } else {
                                "🎮 Treasure Dive or Blackjack · 🎒 Bag: $totalDishes treat(s) ready!"
                            }
                        } else {
                            binding.btnFeedPet.text = if (isModern) "Feed" else "🦴 Feed"
                            binding.tvFoodBagSubtitle.text = if (isModern) {
                                "Treasure Dive or Blackjack · 0 treats (Quick-buy bone 15 Coins)"
                            } else {
                                "🎮 Treasure Dive or Blackjack · 🎒 Bag: 0 treats (Quick-buy bone 15 🪙)"
                            }
                        }
                    }
                }

                launch {
                    viewModel.reactionEvent.collect { reactionText ->
                        appContainer.soundPlayer.play(Sfx.POTION)
                        playPetActionReaction(reactionText, durationMs = 2500L)
                    }
                }

                launch {
                    viewModel.actionFeedback.collect { message ->
                        showHqToast(message)
                    }
                }
            }
        }
    }

    private fun updatePetVisibility(pet: PetItem?, isHydrated: Boolean, loadError: String?) {
        if (!isHydrated && pet == null) {
            binding.pbPetLoading.visibility = View.VISIBLE
            binding.layoutPetError.visibility = View.GONE
            binding.layoutNoPet.visibility = View.GONE
            binding.layoutHasPet.visibility = View.GONE
            return
        }
        binding.pbPetLoading.visibility = View.GONE
        if (pet == null && !loadError.isNullOrBlank()) {
            binding.layoutPetError.visibility = View.VISIBLE
            binding.tvPetErrorMsg.text = readableError(loadError)
            binding.layoutNoPet.visibility = View.GONE
            binding.layoutHasPet.visibility = View.GONE
            return
        }
        binding.layoutPetError.visibility = View.GONE
        renderActivePet(pet)
    }

    private fun playPetActionReaction(speech: String, durationMs: Long) {
        val pet = viewModel.activePet.value ?: return
        if (_binding == null) return

        binding.tvPetSpeech.text = speech

        binding.ivPetSprite.animate().cancel()
        binding.ivPetSprite.scaleX = 0.85f
        binding.ivPetSprite.scaleY = 0.85f
        binding.ivPetSprite.translationY = 0f
        binding.ivPetSprite.animate()
            .scaleX(1.14f)
            .scaleY(1.14f)
            .translationY(-18f)
            .setDuration(180L)
            .setInterpolator(OvershootInterpolator(2.0f))
            .withEndAction {
                if (_binding != null) {
                    binding.ivPetSprite.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .translationY(0f)
                        .setDuration(220L)
                        .start()
                }
            }
            .start()

        val drawableRes = SpriteAnimator.resolvePetDrawable(
            requireContext(),
            pet.petType,
            pet.spriteKey,
        )

        actionAnimJob?.cancel()
        isPlayingActionRow = true
        spriteAnimator?.stop()
        spriteAnimator = SpriteAnimator.startAnimation(
            imageView = binding.ivPetSprite,
            drawableRes = drawableRes,
            rows = 3,
            cols = 4,
            targetRow = 1,
            frameCount = 4,
            fps = 8,
        )

        actionAnimJob = viewLifecycleOwner.lifecycleScope.launch {
            delay(durationMs)
            isPlayingActionRow = false
            if (_binding != null) {
                startIdleOrSleepSprite(viewModel.activePet.value)
            }
        }
    }

    private fun renderActivePet(pet: PetItem?) {
        if (pet == null) {
            actionAnimJob?.cancel()
            isPlayingActionRow = false
            petFloatAnimator?.cancel()
            petFloatAnimator = null
            spriteAnimator?.stop()
            spriteAnimator = null
            binding.layoutNoPet.visibility = View.VISIBLE
            binding.layoutHasPet.visibility = View.GONE
            return
        }

        binding.layoutNoPet.visibility = View.GONE
        binding.layoutHasPet.visibility = View.VISIBLE

        val ctx = requireContext()
        binding.tvPetName.text = UiLocaleMapper.petSpeciesName(ctx, pet.petType, pet.name)

        val isModern = ctx.isModernTheme()
        val rarityLabel = UiLocaleMapper.rarityLabel(ctx, pet.rarity)
        val (rarityStr, rarityColorRes) = when (pet.rarity.lowercase()) {
            "secret" -> (if (isModern) rarityLabel else "🔮 $rarityLabel") to R.color.hq_crimson
            "legendary" -> (if (isModern) rarityLabel else "🟡 $rarityLabel") to R.color.hq_gold
            "epic" -> (if (isModern) rarityLabel else "🟣 $rarityLabel") to R.color.hq_violet
            "rare" -> (if (isModern) rarityLabel else "🔵 $rarityLabel") to R.color.hq_sky
            else -> (if (isModern) rarityLabel else "🟢 $rarityLabel") to R.color.hq_jade
        }
        binding.tvPetRarity.text = rarityStr
        binding.tvPetRarity.setTextColor(ContextCompat.getColor(ctx, rarityColorRes))
        if (isModern) {
            binding.cardPetStage.setBackgroundResource(R.drawable.art_modern_sanctuary_stage)
        } else {
            binding.cardPetStage.setBackgroundResource(ctx.rarityCardRes(pet.rarity))
        }

        val drawableRes = SpriteAnimator.resolvePetDrawable(
            ctx,
            pet.petType,
            pet.spriteKey,
        )
        val moodSampleFrame = SpriteAnimator.extractFrame(ctx, drawableRes, 3, 4, 0, 0)
        appContainer.ambientMoodStore.updateFromPet(pet.petType, moodSampleFrame)
        if (isModern) {
            val haloTint = ColorUtils.setAlphaComponent(
                appContainer.ambientMoodStore.palette.value.accentColor,
                175,
            )
            binding.viewPetAura.backgroundTintList = ColorStateList.valueOf(haloTint)
        }
        if (petFloatAnimator == null) {
            petFloatAnimator = binding.ivPetSprite.startModernFloat(appContainer.engineSettingsManager)
        }

        val buffTitle = UiLocaleMapper.petBuffTitle(ctx, pet.petType, pet.buffType)
        val buffSummary = UiLocaleMapper.petBuffSummary(ctx, pet.petType, pet.buffType)
        val buffLine = "$buffTitle: $buffSummary"
        binding.tvPetBuff.text = when {
            isModern && pet.isSleeping -> getString(R.string.pet_inactive_fmt, buffLine)
            isModern -> buffLine
            pet.isSleeping -> "💤 ${getString(R.string.pet_inactive_fmt, buffLine)}"
            else -> "✨ $buffLine"
        }
        binding.tvPetBuff.setTextColor(
            ContextCompat.getColor(
                ctx,
                if (pet.isSleeping) R.color.hq_crimson else R.color.hq_jade,
            )
        )

        val affVal = pet.affection.toInt().coerceIn(0, 100)
        binding.tvAffectionVal.text = "$affVal / 100"
        binding.progressAffection.progress = affVal

        if (pet.isSleeping) {
            binding.tvPetMood.text = if (isModern) {
                getString(R.string.pet_mood_sleeping)
            } else {
                "💤 ${getString(R.string.pet_mood_sleeping)}"
            }
            binding.tvPetMood.setTextColor(
                ContextCompat.getColor(ctx, R.color.hq_crimson)
            )
        } else {
            binding.tvPetMood.text = if (isModern) {
                getString(R.string.pet_mood_happy)
            } else {
                "✨ ${getString(R.string.pet_mood_happy)}"
            }
            binding.tvPetMood.setTextColor(
                ContextCompat.getColor(ctx, R.color.hq_jade)
            )
        }

        if (!isPlayingActionRow) {
            startIdleOrSleepSprite(pet)
        }
    }

    private fun startIdleOrSleepSprite(pet: PetItem?) {
        if (pet == null || _binding == null) return
        val drawableRes = SpriteAnimator.resolvePetDrawable(
            requireContext(),
            pet.petType,
            pet.spriteKey,
        )

        spriteAnimator?.stop()
        if (pet.isSleeping) {
            spriteAnimator = SpriteAnimator.startAnimation(
                imageView = binding.ivPetSprite,
                drawableRes = drawableRes,
                rows = 3,
                cols = 4,
                targetRow = 2,
                frameCount = 4,
                fps = 4,
            )
        } else {
            spriteAnimator = SpriteAnimator.startAnimation(
                imageView = binding.ivPetSprite,
                drawableRes = drawableRes,
                rows = 3,
                cols = 4,
                targetRow = 0,
                frameCount = 4,
                fps = 6,
            )
        }
    }

    private fun showPlayPickerSheet() {
        playPickerBottomSheet?.dismiss()
        val isModern = requireContext().isModernTheme()
        val sheet = BottomSheetDialog(requireContext())
        sheet.applyModernSheetChrome()
        val pickerRoot = layoutInflater.inflate(
            if (isModern) R.layout.sheet_play_picker_modern else R.layout.sheet_play_picker,
            null,
            false,
        )
        val pickerBinding = SheetPlayPickerBinding.bind(pickerRoot)
        sheet.setContentView(pickerBinding.root)
        pickerBinding.cardPickTreasureDive.attachSpringPress(appContainer.engineSettingsManager)
        pickerBinding.cardPickBlackjack.attachSpringPress(appContainer.engineSettingsManager)

        val petName = viewModel.activePet.value?.name ?: "your companion"
        pickerBinding.tvPlayPickerSubtitle.text =
            "Choose a mini-game to play with $petName!"

        pickerBinding.cardPickTreasureDive.setOnClickListener {
            val coins = viewModel.player.value?.stats?.coins ?: 0
            if (coins < 10) {
                showHqToast("Need 10 Coins to enter Dragon's Treasure Dive!")
                return@setOnClickListener
            }
            sheet.dismiss()
            showTreasureDiveDialog()
        }

        pickerBinding.cardPickBlackjack.setOnClickListener {
            val coins = viewModel.player.value?.stats?.coins ?: 0
            if (coins < 5) {
                Toast.makeText(
                    requireContext(),
                    "Need 5 Coins to play Lucky Blackjack!",
                    Toast.LENGTH_SHORT,
                ).show()
                return@setOnClickListener
            }
            sheet.dismiss()
            showBlackjackDialog()
        }

        pickerBinding.btnClosePlayPicker.setOnClickListener {
            sheet.dismiss()
        }

        sheet.setOnDismissListener {
            if (playPickerBottomSheet === sheet) {
                playPickerBottomSheet = null
            }
        }
        playPickerBottomSheet = sheet
        sheet.show()
    }

    private fun showBlackjackDialog() {
        blackjackBottomSheet?.dismiss()
        viewModel.resetBlackjack()

        val isModern = requireContext().isModernTheme()
        val sheet = BottomSheetDialog(requireContext())
        sheet.applyModernSheetChrome()
        val bjRoot = layoutInflater.inflate(
            if (isModern) R.layout.sheet_blackjack_modern else R.layout.sheet_blackjack_game,
            null,
            false,
        )
        val bjBinding = SheetBlackjackGameBinding.bind(bjRoot)
        sheet.setContentView(bjBinding.root)
        val settings = appContainer.engineSettingsManager
        listOf(bjBinding.btnBjHit, bjBinding.btnBjStand, bjBinding.btnBjPlayAgain, bjBinding.btnBjClose)
            .forEach { it.attachSpringPress(settings) }

        val pet = viewModel.activePet.value
        val petName = pet?.name ?: "Companion"
        bjBinding.tvBjDealerLabel.text = "$petName's Hand"

        bjDealerPetAnimator?.stop()
        bjDealerPetAnimator = null
        val ivDealerPet = bjRoot.findViewById<ImageView>(R.id.iv_bj_dealer_pet)
        if (isModern && ivDealerPet != null && pet != null) {
            ivDealerPet.visibility = View.VISIBLE
            val drawableRes = SpriteAnimator.resolvePetDrawable(requireContext(), pet.petType, pet.spriteKey)
            bjDealerPetAnimator = SpriteAnimator.startAnimation(
                imageView = ivDealerPet,
                drawableRes = drawableRes,
                rows = 3,
                cols = 4,
                targetRow = if (pet.isSleeping) 2 else 0,
                frameCount = 4,
                fps = if (pet.isSleeping) 4 else 6,
            )
        } else {
            ivDealerPet?.visibility = View.GONE
        }

        var lastSettledTokenOrStatus: String? = null
        var prevPlayerCardCount = 0
        var prevDealerCardCount = 0
        var wasDealerHoleHidden = false

        val collectJob = viewLifecycleOwner.lifecycleScope.launch {
            launch {
                viewModel.player.collect { player ->
                    val coins = player?.stats?.coins ?: 0
                    bjBinding.tvBjCoins.text = if (isModern) "%,d".format(coins) else "🪙 %,d".format(coins)
                    val busy = viewModel.isBlackjackBusy.value
                    val canAfford = coins >= 5
                    bjBinding.btnBjPlayAgain.isEnabled = !busy && canAfford
                    bjBinding.btnBjPlayAgain.text = when {
                        isModern && canAfford -> "Deal Again (5 Coins)"
                        isModern -> "Need 5 Coins"
                        canAfford -> "🔄 Deal Again (5 🪙)"
                        else -> "Need 5 🪙"
                    }
                }
            }
            launch {
                viewModel.isBlackjackBusy.collect { busy ->
                    val coins = viewModel.player.value?.stats?.coins ?: 0
                    bjBinding.btnBjHit.isEnabled = !busy
                    bjBinding.btnBjStand.isEnabled = !busy
                    bjBinding.btnBjPlayAgain.isEnabled = !busy && coins >= 5
                }
            }
            launch {
                viewModel.blackjackState.collect { state ->
                    if (state != null) {
                        val isPlaying = state.status == "playing"
                        val dealerHasHidden = state.dealerCards.any { it == "??" }
                        val animateRevealHole = wasDealerHoleHidden && !dealerHasHidden
                        renderBlackjackState(
                            bjBinding = bjBinding,
                            state = state,
                            lastSoundKey = lastSettledTokenOrStatus,
                            prevPlayerCardCount = prevPlayerCardCount,
                            prevDealerCardCount = prevDealerCardCount,
                            animateRevealHole = animateRevealHole,
                            markSoundKey = { soundKey -> lastSettledTokenOrStatus = soundKey },
                        )
                        prevPlayerCardCount = state.playerCards.size
                        prevDealerCardCount = state.dealerCards.size
                        wasDealerHoleHidden = isPlaying && dealerHasHidden
                    } else {
                        prevPlayerCardCount = 0
                        prevDealerCardCount = 0
                        wasDealerHoleHidden = false
                        bjBinding.tvBjDealerScore.text = "Dealing..."
                        bjBinding.tvBjPlayerScore.text = "Dealing..."
                        bjBinding.tvBjMessage.text = "Shuffling celestial deck..."
                        bjBinding.layoutBjPlayActions.visibility = View.GONE
                        bjBinding.btnBjPlayAgain.visibility = View.GONE
                    }
                }
            }
        }

        sheet.setOnDismissListener {
            collectJob.cancel()
            bjDealerPetAnimator?.stop()
            bjDealerPetAnimator = null
            viewModel.resetBlackjack()
            if (blackjackBottomSheet === sheet) {
                blackjackBottomSheet = null
            }
        }

        bjBinding.btnBjHit.setOnClickListener {
            HapticHelper.light(it, appContainer.engineSettingsManager)
            appContainer.soundPlayer.play(Sfx.CARD_HIT)
            viewModel.hitBlackjack()
        }
        bjBinding.btnBjStand.setOnClickListener {
            HapticHelper.light(it, appContainer.engineSettingsManager)
            appContainer.soundPlayer.play(Sfx.CARD_STAND)
            viewModel.standBlackjack()
        }
        bjBinding.btnBjPlayAgain.setOnClickListener {
            val coins = viewModel.player.value?.stats?.coins ?: 0
            if (coins < 5) {
                showHqToast("Need 5 Coins to play Lucky Blackjack!")
                return@setOnClickListener
            }
            lastSettledTokenOrStatus = null
            prevPlayerCardCount = 0
            prevDealerCardCount = 0
            wasDealerHoleHidden = false
            HapticHelper.light(it, appContainer.engineSettingsManager)
            appContainer.soundPlayer.play(Sfx.CARD_HIT)
            viewModel.startBlackjack()
        }
        bjBinding.btnBjClose.setOnClickListener { sheet.dismiss() }

        blackjackBottomSheet = sheet
        sheet.show()
        appContainer.soundPlayer.play(Sfx.CARD_HIT)
        viewModel.startBlackjack()
    }

    private fun renderBlackjackState(
        bjBinding: SheetBlackjackGameBinding,
        state: BlackjackStateResponse,
        lastSoundKey: String?,
        prevPlayerCardCount: Int,
        prevDealerCardCount: Int,
        animateRevealHole: Boolean,
        markSoundKey: (String) -> Unit,
    ) {
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val settings = appContainer.engineSettingsManager
        val reducedMotion = settings.reducedMotionEnabled.value

        bjBinding.tvBjCoins.text = if (isModern) "%,d".format(state.remainingCoins) else "🪙 %,d".format(state.remainingCoins)
        bjBinding.tvBjPlayerScore.text = "Score: ${state.playerScore}"
        val dealerHasHidden = state.dealerCards.any { it == "??" }
        bjBinding.tvBjDealerScore.text = if (dealerHasHidden) {
            if (isModern) "${state.dealerScore} + ?" else "Showing: ${state.dealerScore} + ?"
        } else {
            "Score: ${state.dealerScore}"
        }

        renderBlackjackCardsRow(
            container = bjBinding.layoutBjDealerCards,
            cards = state.dealerCards,
            animateFromIndex = if (prevDealerCardCount > 0) prevDealerCardCount else Int.MAX_VALUE,
            flipIndex = if (animateRevealHole) 1 else -1,
            reducedMotion = reducedMotion,
        )
        renderBlackjackCardsRow(
            container = bjBinding.layoutBjPlayerCards,
            cards = state.playerCards,
            animateFromIndex = if (prevPlayerCardCount > 0) prevPlayerCardCount else 0,
            flipIndex = -1,
            reducedMotion = reducedMotion,
        )

        bjBinding.tvBjMessage.text = state.message
        val isPlaying = state.status == "playing"
        bjBinding.layoutBjPlayActions.visibility = if (isPlaying) View.VISIBLE else View.GONE
        bjBinding.btnBjPlayAgain.visibility = if (isPlaying) View.GONE else View.VISIBLE

        val msgColorRes = when (state.status) {
            "player_win" -> if (isModern) R.color.modern_accent_ivory else R.color.hq_gold
            "push" -> if (isModern) R.color.modern_sky else R.color.hq_sky
            "pet_win", "player_bust" -> if (isModern) R.color.modern_crimson else R.color.hq_crimson
            else -> if (isModern) R.color.modern_text_primary else R.color.hq_text_primary
        }
        bjBinding.tvBjMessage.setTextColor(ContextCompat.getColor(ctx, msgColorRes))

        if (!isPlaying) {
            val soundKey = "${state.status}_${state.playerCards.joinToString()}_${state.dealerCards.joinToString()}"
            if (lastSoundKey != soundKey) {
                markSoundKey(soundKey)
                when (state.status) {
                    "player_win" -> {
                        appContainer.soundPlayer.play(Sfx.WIN)
                        HapticHelper.success(bjBinding.root, settings)
                        if (!reducedMotion) {
                            bjBinding.tvBjMessage.scaleX = 0.9f
                            bjBinding.tvBjMessage.scaleY = 0.9f
                            bjBinding.tvBjMessage.animate()
                                .scaleX(1.08f)
                                .scaleY(1.08f)
                                .setDuration(160L)
                                .withEndAction {
                                    bjBinding.tvBjMessage.animate()
                                        .scaleX(1f)
                                        .scaleY(1f)
                                        .setDuration(140L)
                                        .start()
                                }
                                .start()
                        }
                    }
                    "player_bust" -> {
                        appContainer.soundPlayer.play(Sfx.BUST)
                        HapticHelper.error(bjBinding.root, settings)
                        if (!reducedMotion) {
                            val d = resources.displayMetrics.density
                            ObjectAnimator.ofFloat(
                                bjBinding.layoutBjPlayerCards,
                                View.TRANSLATION_X,
                                0f, -12f * d, 12f * d, -8f * d, 8f * d, -4f * d, 4f * d, 0f,
                            ).apply {
                                duration = 300L
                                start()
                            }
                        }
                    }
                    "push" -> {
                        appContainer.soundPlayer.play(Sfx.CORRECT)
                    }
                    else -> {
                        appContainer.soundPlayer.play(Sfx.WRONG)
                        HapticHelper.error(bjBinding.root, settings)
                    }
                }
            }
        }
    }

    private fun renderBlackjackCardsRow(
        container: LinearLayout,
        cards: List<String>,
        animateFromIndex: Int,
        flipIndex: Int,
        reducedMotion: Boolean,
    ) {
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val density = resources.displayMetrics.density
        container.removeAllViews()

        if (isModern) {
            val inkBlack = android.graphics.Color.parseColor("#181920")
            val inkRed = android.graphics.Color.parseColor("#DC2638")
            cards.forEachIndexed { index, cardLabel ->
                val isHidden = cardLabel == "??"
                val cardView = layoutInflater.inflate(R.layout.view_modern_playing_card, container, false)
                cardView.layoutParams = LinearLayout.LayoutParams(
                    (58 * density).toInt(),
                    (82 * density).toInt(),
                ).apply {
                    marginEnd = if (index < cards.size - 1) (8 * density).toInt() else 0
                }
                val faceGroup = cardView.findViewById<View>(R.id.card_face_group)
                val ivBack = cardView.findViewById<ImageView>(R.id.iv_card_back)

                if (isHidden) {
                    faceGroup.visibility = View.GONE
                    ivBack.visibility = View.VISIBLE
                } else {
                    val suitChar = cardLabel.lastOrNull() ?: '♠'
                    val rankStr = cardLabel.dropLast(1).ifEmpty { cardLabel }
                    val (suitRes, isRed) = when (suitChar) {
                        '♥' -> R.drawable.ic_suit_heart to true
                        '♦' -> R.drawable.ic_suit_diamond to true
                        '♣' -> R.drawable.ic_suit_club to false
                        else -> R.drawable.ic_suit_spade to false
                    }
                    val ink = if (isRed) inkRed else inkBlack
                    cardView.findViewById<TextView>(R.id.tv_card_rank_top).apply {
                        text = rankStr
                        setTextColor(ink)
                    }
                    cardView.findViewById<TextView>(R.id.tv_card_rank_bottom).apply {
                        text = rankStr
                        setTextColor(ink)
                    }
                    cardView.findViewById<ImageView>(R.id.iv_card_suit_top).setImageResource(suitRes)
                    cardView.findViewById<ImageView>(R.id.iv_card_suit_center).setImageResource(suitRes)
                    cardView.findViewById<ImageView>(R.id.iv_card_suit_bottom).setImageResource(suitRes)
                    faceGroup.visibility = View.VISIBLE
                    ivBack.visibility = View.GONE
                }

                container.addView(cardView)

                if (!reducedMotion) {
                    if (index == flipIndex && !isHidden) {
                        cardView.cameraDistance = 8000f * density
                        faceGroup.visibility = View.GONE
                        ivBack.visibility = View.VISIBLE
                        cardView.rotationY = 0f
                        cardView.animate()
                            .rotationY(90f)
                            .setDuration(130L)
                            .withEndAction {
                                ivBack.visibility = View.GONE
                                faceGroup.visibility = View.VISIBLE
                                cardView.rotationY = -90f
                                cardView.animate()
                                    .rotationY(0f)
                                    .setDuration(160L)
                                    .start()
                            }
                            .start()
                    } else if (index >= animateFromIndex) {
                        cardView.translationX = 40f * density
                        cardView.alpha = 0f
                        cardView.animate()
                            .translationX(0f)
                            .alpha(1f)
                            .setDuration(190L)
                            .start()
                    }
                }
            }
            return
        }

        val statPillBg = ctx.resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)
        val cardRaisedBg = ctx.resolveAttrRes(R.attr.hqCardRaisedBg, R.drawable.bg_card_raised)
        cards.forEachIndexed { index, cardLabel ->
            val isHidden = cardLabel == "??"
            val isRed = cardLabel.contains("♥") || cardLabel.contains("♦")
            val cardView = TextView(ctx).apply {
                text = if (isHidden) "?" else cardLabel
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(
                    ContextCompat.getColor(
                        ctx,
                        when {
                            isHidden -> R.color.hq_gold
                            isRed -> R.color.hq_crimson
                            else -> R.color.hq_text_primary
                        }
                    )
                )
                setBackgroundResource(
                    if (isHidden) statPillBg else cardRaisedBg
                )
                layoutParams = LinearLayout.LayoutParams(
                    (46 * density).toInt(),
                    (62 * density).toInt(),
                ).apply {
                    marginEnd = if (index < cards.size - 1) (8 * density).toInt() else 0
                }
            }
            container.addView(cardView)

            if (!reducedMotion) {
                if (index == flipIndex) {
                    cardView.scaleX = 0f
                    cardView.animate()
                        .scaleX(1f)
                        .setDuration(220L)
                        .start()
                } else if (index >= animateFromIndex) {
                    cardView.translationX = 40f * density
                    cardView.alpha = 0f
                    cardView.animate()
                        .translationX(0f)
                        .alpha(1f)
                        .setDuration(180L)
                        .start()
                }
            }
        }
    }

    private fun showFeedPickerSheet() {
        feedBottomSheet?.dismiss()
        feedSheetAnimators.forEach { it.stop() }
        feedSheetAnimators.clear()

        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val sheet = BottomSheetDialog(ctx)
        sheet.applyModernSheetChrome()

        fun dp(value: Int): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()

        val rootScroll = ScrollView(ctx).apply {
            isFillViewport = true
            setBackgroundResource(ctx.resolveAttrRes(R.attr.hqSheetBg, R.drawable.bg_card_raised))
        }

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(14), dp(20), dp(24))
        }

        val handle = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(4)).apply {
                bottomMargin = dp(14)
            }
            setBackgroundResource(if (isModern) R.drawable.bg_modern_pill else R.drawable.bg_card)
        }
        container.addView(handle)

        val petName = viewModel.activePet.value?.name ?: "Companion"
        val tvTitle = TextView(ctx).apply {
            text = if (isModern) "Choose Treat for $petName" else "🦴 Choose Treat for $petName"
            setTextColor(ContextCompat.getColor(ctx, if (isModern) R.color.modern_text_primary else R.color.hq_gold))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        container.addView(tvTitle)

        val tvSub = TextView(ctx).apply {
            setTextColor(ContextCompat.getColor(ctx, if (isModern) R.color.modern_text_secondary else R.color.hq_text_secondary))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(14)
            }
        }
        container.addView(tvSub)

        val bagListContainer = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        container.addView(bagListContainer)

        val btnQuickSnack = MaterialButton(ctx).apply {
            isAllCaps = false
            text = if (isModern) {
                "Quick Buy & Feed Spirit Bone (15 Coins · +15 Bond)"
            } else {
                "🦴 Quick Buy & Feed Crispy Spirit Bone (15 🪙 · +15 ❤️)"
            }
            setTextColor(ContextCompat.getColor(ctx, if (isModern) R.color.modern_accent_on else R.color.hq_bg_deep))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(ctx, if (isModern) R.color.modern_accent_ivory else R.color.hq_gold)
            )
            cornerRadius = dp(if (isModern) 23 else 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6)
            }
            attachSpringPress(appContainer.engineSettingsManager)
            setOnClickListener {
                viewModel.feedPet("quick_snack")
            }
        }
        container.addView(btnQuickSnack)

        val btnVisitShop = MaterialButton(ctx).apply {
            isAllCaps = false
            text = if (isModern) "Visit Merchant Market" else "🛒 Visit Merchant Shop"
            setTextColor(ContextCompat.getColor(ctx, if (isModern) R.color.modern_accent_ivory else R.color.hq_gold))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(ctx, if (isModern) R.color.modern_surface_pill else R.color.hq_surface)
            )
            strokeColor = ColorStateList.valueOf(
                ContextCompat.getColor(ctx, if (isModern) R.color.modern_hairline_strong else R.color.hq_stroke_gold)
            )
            strokeWidth = dp(1)
            cornerRadius = dp(if (isModern) 23 else 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(8)
            }
            attachSpringPress(appContainer.engineSettingsManager)
            setOnClickListener {
                sheet.dismiss()
                findNavController().navigate(R.id.shopFragment)
            }
        }
        container.addView(btnVisitShop)

        val btnCloseFeed = MaterialButton(ctx).apply {
            isAllCaps = false
            text = "Done"
            setTextColor(ContextCompat.getColor(ctx, if (isModern) R.color.modern_text_secondary else R.color.hq_text_secondary))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(ctx, if (isModern) R.color.modern_surface_glass else R.color.hq_surface_high)
            )
            cornerRadius = dp(if (isModern) 23 else 14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(8)
            }
            attachSpringPress(appContainer.engineSettingsManager)
            setOnClickListener { sheet.dismiss() }
        }
        container.addView(btnCloseFeed)

        fun renderFeedSheetContents() {
            val bagItems = viewModel.foodBag.value
            val catalogMap = viewModel.foodCatalog.value.associateBy { it.id }
            val currentAffection = viewModel.activePet.value?.affection ?: 0f
            val isFull = currentAffection >= 100f
            val busy = viewModel.isFeeding.value
            val totalDishes = bagItems.sumOf { it.quantity }

            tvSub.text = when {
                isModern && isFull -> "Max Bond Reached (100/100) · Bag: $totalDishes treat(s)"
                isModern -> "Bond ${currentAffection.toInt()}/100 · Bag: $totalDishes treat(s)"
                isFull -> "❤️ Max Affection Reached (100 / 100) · Bag: $totalDishes treat(s)"
                else -> "❤️ Affection: ${currentAffection.toInt()}/100 · 🎒 Bag: $totalDishes treat(s)"
            }
            tvSub.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    when {
                        isFull && isModern -> R.color.modern_jade
                        isFull -> R.color.hq_jade
                        isModern -> R.color.modern_text_secondary
                        else -> R.color.hq_text_secondary
                    },
                )
            )

            btnQuickSnack.isEnabled = !busy && !isFull
            btnQuickSnack.alpha = if (btnQuickSnack.isEnabled) 1.0f else 0.5f
            btnQuickSnack.text = when {
                isFull && isModern -> "Companion Bond Full (100/100)"
                isFull -> "❤️ Companion Affection Full (100/100)"
                busy && isModern -> "Feeding..."
                busy -> "🦴 Feeding..."
                isModern -> "Quick Buy & Feed Spirit Bone (15 Coins · +15 Bond)"
                else -> "🦴 Quick Buy & Feed Crispy Spirit Bone (15 🪙 · +15 ❤️)"
            }

            feedSheetAnimators.forEach { it.stop() }
            feedSheetAnimators.clear()
            bagListContainer.removeAllViews()

            if (bagItems.isEmpty()) {
                val tvEmpty = TextView(ctx).apply {
                    text = "Your treat bag is empty!\nUse Quick Spirit Bone below or visit the Merchant Market."
                    setTextColor(ContextCompat.getColor(ctx, if (isModern) R.color.modern_text_muted else R.color.hq_text_muted))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    gravity = Gravity.CENTER
                    setBackgroundResource(ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card))
                    setPadding(dp(16), dp(18), dp(16), dp(18))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        bottomMargin = dp(12)
                    }
                }
                bagListContainer.addView(tvEmpty)
            } else {
                for (item in bagItems) {
                    val cat = catalogMap[item.itemId]
                    val icon = item.iconEmoji.ifBlank { cat?.iconEmoji ?: "🦴" }
                    val aff = if (item.affectionBoost > 0) item.affectionBoost else (cat?.affectionBoost ?: 15)
                    val hp = if (item.hpRestore > 0) item.hpRestore else (cat?.hpRestore ?: 0)
                    val statSummary = when {
                        isModern && hp > 0 -> "+$aff Bond · +$hp HP"
                        isModern -> "+$aff Bond"
                        hp > 0 -> "+$aff ❤️ · +$hp HP"
                        else -> "+$aff ❤️ Affection"
                    }

                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card))
                        val pad = dp(12)
                        setPadding(pad, pad, pad, pad)
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply {
                            bottomMargin = dp(8)
                        }
                    }

                    val iconBox = FrameLayout(ctx).apply {
                        setBackgroundResource(
                            if (isModern) R.drawable.bg_modern_circle_btn
                            else ctx.resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)
                        )
                        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
                    }
                    val spriteMeta = SpriteAnimator.resolveShopItemSprite(
                        ctx,
                        item.spriteRes ?: cat?.spriteRes,
                        item.itemId,
                    )
                    if (spriteMeta != null) {
                        val iv = ImageView(ctx).apply {
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            layoutParams = FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER)
                        }
                        iconBox.addView(iv)
                        feedSheetAnimators.add(
                            SpriteAnimator.startHorizontalStripAnimation(
                                imageView = iv,
                                drawableRes = spriteMeta.drawableRes,
                                cols = spriteMeta.cols,
                                fps = 8,
                                scaleFactor = 3,
                            )
                        )
                    } else {
                        val tvEmoji = TextView(ctx).apply {
                            text = if (isModern) item.name.take(1).uppercase() else icon
                            setTextColor(ContextCompat.getColor(ctx, R.color.modern_accent_ivory))
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isModern) 16f else 22f)
                            gravity = Gravity.CENTER
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                Gravity.CENTER,
                            )
                        }
                        iconBox.addView(tvEmoji)
                    }
                    row.addView(iconBox)

                    val infoCol = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f,
                        ).apply {
                            marginStart = dp(10)
                        }
                    }
                    val tvTreatName = TextView(ctx).apply {
                        text = "${item.name} (x${item.quantity})"
                        setTextColor(ContextCompat.getColor(ctx, if (isModern) R.color.modern_text_primary else R.color.hq_text_primary))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        typeface = Typeface.DEFAULT_BOLD
                    }
                    val tvTreatStat = TextView(ctx).apply {
                        text = statSummary
                        setTextColor(ContextCompat.getColor(ctx, if (isModern) R.color.modern_jade else R.color.hq_gold))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    }
                    infoCol.addView(tvTreatName)
                    infoCol.addView(tvTreatStat)
                    row.addView(infoCol)

                    val btnFeedRow = MaterialButton(ctx).apply {
                        isAllCaps = false
                        text = when {
                            isFull -> "Full"
                            busy -> "..."
                            else -> "Feed"
                        }
                        isEnabled = !busy && !isFull
                        alpha = if (isEnabled) 1.0f else 0.5f
                        insetTop = 0
                        insetBottom = 0
                        setTextColor(ContextCompat.getColor(ctx, if (isModern) R.color.modern_accent_on else R.color.hq_bg_deep))
                        backgroundTintList = ColorStateList.valueOf(
                            ContextCompat.getColor(ctx, if (isModern) R.color.modern_accent_ivory else R.color.hq_gold)
                        )
                        cornerRadius = dp(if (isModern) 18 else 10)
                        minHeight = dp(36)
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            dp(36),
                        )
                        setOnClickListener { viewModel.feedPet(item.itemId) }
                    }
                    row.addView(btnFeedRow)
                    bagListContainer.addView(row)
                }
            }
        }

        renderFeedSheetContents()
        val feedObserveJob = viewLifecycleOwner.lifecycleScope.launch {
            launch { viewModel.foodBag.collect { renderFeedSheetContents() } }
            launch { viewModel.activePet.collect { renderFeedSheetContents() } }
            launch { viewModel.isFeeding.collect { renderFeedSheetContents() } }
        }

        rootScroll.addView(container)
        sheet.setContentView(rootScroll)
        sheet.setOnDismissListener {
            feedObserveJob.cancel()
            feedSheetAnimators.forEach { it.stop() }
            feedSheetAnimators.clear()
            if (feedBottomSheet === sheet) {
                feedBottomSheet = null
            }
        }
        feedBottomSheet = sheet
        sheet.show()
    }

    private fun showTreasureDiveDialog() {
        treasureDiveBottomSheet?.dismiss()
        viewModel.resetTreasureDive()

        val isModern = requireContext().isModernTheme()
        val sheet = BottomSheetDialog(requireContext())
        sheet.applyModernSheetChrome()
        val tdRoot = layoutInflater.inflate(
            if (isModern) R.layout.sheet_treasure_dive_modern else R.layout.sheet_treasure_dive,
            null,
            false,
        )
        val tdBinding = SheetTreasureDiveBinding.bind(tdRoot)
        sheet.setContentView(tdBinding.root)
        val settings = appContainer.engineSettingsManager
        listOf(
            tdBinding.btnTdChest0,
            tdBinding.btnTdChest1,
            tdBinding.btnTdChest2,
            tdBinding.btnTdCashout,
            tdBinding.btnTdDiveAgain,
            tdBinding.btnTdClose,
        ).forEach { it.attachSpringPress(settings) }

        var lastTransitionKey: String? = null

        val collectJob = viewLifecycleOwner.lifecycleScope.launch {
            launch {
                viewModel.player.collect { player ->
                    val coins = player?.stats?.coins ?: 0
                    val st = viewModel.treasureDiveState.value
                    val isFinalOrEmpty = st == null ||
                        st.phase in setOf(DivePhase.TRAPPED, DivePhase.CASHED_OUT, DivePhase.JACKPOT)
                    if (isFinalOrEmpty) {
                        tdBinding.tvTdCoins.text = if (isModern) "%,d".format(coins) else "🪙 %,d".format(coins)
                    }
                    if (st != null && st.phase in setOf(DivePhase.TRAPPED, DivePhase.CASHED_OUT, DivePhase.JACKPOT)) {
                        val canAfford = coins >= st.stakeCoins
                        tdBinding.btnTdDiveAgain.isEnabled = canAfford
                        tdBinding.btnTdDiveAgain.text = when {
                            isModern && canAfford -> "Dive Again (10 Coins)"
                            isModern -> "Need 10 Coins"
                            canAfford -> "🔄 Dive Again (10 🪙)"
                            else -> "Need 10 🪙"
                        }
                    }
                }
            }
            launch {
                viewModel.treasureDiveState.collect { state ->
                    if (state != null) {
                        val key = "${state.roundId}:${state.phase}:${state.floor}:${state.pickedChestIndex}"
                        val isNew = lastTransitionKey != key
                        if (isNew) {
                            lastTransitionKey = key
                        }
                        renderTreasureDiveState(tdBinding, state, isNew)
                    } else {
                        stopTreasureDiveIdleAnimations(tdBinding)
                        tdBinding.tvTdFloorBadge.text = "Floor 1 / 4"
                        tdBinding.tvTdCurrentLoot.text = if (isModern) "Secured: 0 · +0 Bond" else "Safe: 0 🪙 · +0 ❤️"
                        tdBinding.tvTdNextLoot.text = if (isModern) "Next vault: +12 Coins & +6 Affection" else "Clear Floor 1 for: +12 🪙 & +6 ❤️"
                        tdBinding.tvTdMessage.text = "Pick a chest!"
                        tdBinding.btnTdCashout.isEnabled = false
                        tdBinding.btnTdDiveAgain.visibility = View.GONE
                    }
                }
            }
        }

        sheet.setOnDismissListener {
            collectJob.cancel()
            stopTreasureDiveIdleAnimations(tdBinding)
            viewModel.onTreasureDiveSheetDismissed()
            if (treasureDiveBottomSheet === sheet) {
                treasureDiveBottomSheet = null
            }
        }

        val reducedMotion = { appContainer.engineSettingsManager.reducedMotionEnabled.value }
        tdBinding.btnTdChest0.setOnClickListener { viewModel.pickTreasureChest(0, reducedMotion()) }
        tdBinding.btnTdChest1.setOnClickListener { viewModel.pickTreasureChest(1, reducedMotion()) }
        tdBinding.btnTdChest2.setOnClickListener { viewModel.pickTreasureChest(2, reducedMotion()) }
        tdBinding.btnTdCashout.setOnClickListener { viewModel.cashoutTreasureDive() }
        tdBinding.btnTdDiveAgain.setOnClickListener {
            val coins = viewModel.player.value?.stats?.coins ?: 0
            if (coins < 10) {
                showHqToast("Need 10 Coins to enter Dragon's Treasure Dive!")
                return@setOnClickListener
            }
            lastTransitionKey = null
            viewModel.startTreasureDive()
        }
        tdBinding.btnTdClose.setOnClickListener { sheet.dismiss() }

        treasureDiveBottomSheet = sheet
        sheet.show()
        viewModel.startTreasureDive()
    }

    private fun stopTreasureDiveIdleAnimations(tdBinding: SheetTreasureDiveBinding?) {
        tdIdleAnimators.forEach { it.cancel() }
        tdIdleAnimators.clear()
        if (tdBinding != null) {
            listOf(tdBinding.btnTdChest0, tdBinding.btnTdChest1, tdBinding.btnTdChest2).forEach { card ->
                card.rotation = 0f
            }
        }
    }

    private fun renderTreasureDiveFloorDots(container: LinearLayout, state: LocalTreasureDiveUiState) {
        val ctx = requireContext()
        val density = resources.displayMetrics.density
        container.removeAllViews()
        val isActiveFloorPhase = state.phase in setOf(DivePhase.IDLE, DivePhase.REVEAL_SAFE, DivePhase.CLOSING)

        if (ctx.isModernTheme()) {
            val tiers = listOf(12, 22, 38, 65)
            val jadeColor = ContextCompat.getColor(ctx, R.color.modern_jade)
            val ivoryColor = ContextCompat.getColor(ctx, R.color.modern_accent_ivory)
            val mutedColor = ContextCompat.getColor(ctx, R.color.modern_text_muted)
            val surfaceCleared = ColorUtils.setAlphaComponent(jadeColor, 34)
            val surfaceCurrent = ColorUtils.setAlphaComponent(ivoryColor, 30)
            val surfaceIdle = ContextCompat.getColor(ctx, R.color.modern_surface_pill)
            val hairline = ContextCompat.getColor(ctx, R.color.modern_hairline)
            val strokePx = (1.2f * density).toInt().coerceAtLeast(1)
            val gapPx = (6 * density).toInt()

            tiers.forEachIndexed { idx, coinTier ->
                val floorIdx = idx + 1
                val isCleared = floorIdx <= state.clearedFloors
                val isCurrent = isActiveFloorPhase && floorIdx == state.floor && !isCleared
                val pillBg = GradientDrawable().apply {
                    cornerRadius = 12f * density
                    when {
                        isCleared -> {
                            setColor(surfaceCleared)
                            setStroke(strokePx, jadeColor)
                        }
                        isCurrent -> {
                            setColor(surfaceCurrent)
                            setStroke(strokePx, ivoryColor)
                        }
                        else -> {
                            setColor(surfaceIdle)
                            setStroke(strokePx, hairline)
                        }
                    }
                }
                val stepTv = TextView(ctx).apply {
                    text = "F$floorIdx · +$coinTier"
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = Typeface.DEFAULT_BOLD
                    includeFontPadding = false
                    setPadding(0, (6 * density).toInt(), 0, (6 * density).toInt())
                    setTextColor(
                        when {
                            isCleared -> jadeColor
                            isCurrent -> ivoryColor
                            else -> mutedColor
                        }
                    )
                    background = pillBg
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f,
                    ).apply {
                        marginEnd = if (idx < tiers.lastIndex) gapPx else 0
                    }
                }
                container.addView(stepTv)
            }
            return
        }

        val sizePx = (10 * density).toInt()
        val gapPx = (6 * density).toInt()
        val strokePx = (2 * density).toInt().coerceAtLeast(1)
        val goldColor = ContextCompat.getColor(ctx, R.color.hq_gold)
        val surfaceColor = ContextCompat.getColor(ctx, R.color.hq_surface)
        val strokeColor = ContextCompat.getColor(ctx, R.color.hq_stroke)

        for (floorIdx in 1..state.maxFloors) {
            val isCleared = floorIdx <= state.clearedFloors
            val isCurrent = isActiveFloorPhase && floorIdx == state.floor && !isCleared
            val dotDrawable = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                when {
                    isCleared -> setColor(goldColor)
                    isCurrent -> {
                        setColor(surfaceColor)
                        setStroke(strokePx, goldColor)
                    }
                    else -> setColor(strokeColor)
                }
            }
            val dotView = View(ctx).apply {
                background = dotDrawable
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    marginEnd = if (floorIdx < state.maxFloors) gapPx else 0
                }
            }
            container.addView(dotView)
        }
    }

    private fun renderTreasureDiveState(
        tdBinding: SheetTreasureDiveBinding,
        state: LocalTreasureDiveUiState,
        isNewTransition: Boolean,
    ) {
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val settings = appContainer.engineSettingsManager
        val reducedMotion = settings.reducedMotionEnabled.value
        val density = resources.displayMetrics.density

        tdBinding.tvTdCoins.text = if (isModern) "%,d".format(state.remainingCoins) else "🪙 %,d".format(state.remainingCoins)
        tdBinding.tvTdFloorBadge.text = "Floor ${state.floor} / ${state.maxFloors}"
        renderTreasureDiveFloorDots(tdBinding.layoutTdFloorDots, state)
        tdBinding.tvTdCurrentLoot.text = if (isModern) {
            "Secured: ${state.currentPayoutCoins} · +${state.currentAffectionReward.toInt()} Bond"
        } else {
            "Safe: ${state.currentPayoutCoins} 🪙 · +${state.currentAffectionReward.toInt()} ❤️"
        }
        tdBinding.tvTdNextLoot.text = when (state.phase) {
            DivePhase.IDLE, DivePhase.REVEAL_SAFE, DivePhase.CLOSING -> if (isModern) {
                "Floor ${state.floor} reward: +${state.nextPayoutCoins} Coins & +${state.nextAffectionReward.toInt()} Affection"
            } else {
                "Clear Floor ${state.floor} for: +${state.nextPayoutCoins} 🪙 & +${state.nextAffectionReward.toInt()} ❤️ (1 Trap hidden!)"
            }
            DivePhase.JACKPOT -> if (isModern) "Cleared all ${state.maxFloors} dragon vaults." else "👑 Cleared all ${state.maxFloors} floors!"
            DivePhase.CASHED_OUT -> if (isModern) "Escaped safely with your treasure." else "💰 Escaped safely with your treasure!"
            DivePhase.TRAPPED -> if (isModern) "The dragon's trap sprung." else "💥 The Dragon's Trap snapped!"
        }
        tdBinding.tvTdMessage.text = state.message

        val msgColor = when (state.phase) {
            DivePhase.JACKPOT, DivePhase.CASHED_OUT, DivePhase.REVEAL_SAFE ->
                if (isModern) R.color.modern_jade else R.color.hq_jade
            DivePhase.TRAPPED ->
                if (isModern) R.color.modern_crimson else R.color.hq_crimson
            DivePhase.IDLE, DivePhase.CLOSING ->
                if (isModern) R.color.modern_text_primary else R.color.hq_text_primary
        }
        tdBinding.tvTdMessage.setTextColor(ContextCompat.getColor(ctx, msgColor))

        val chestCards = listOf(tdBinding.btnTdChest0, tdBinding.btnTdChest1, tdBinding.btnTdChest2)
        val chestIcons = listOf(tdBinding.tvTdChestIcon0, tdBinding.tvTdChestIcon1, tdBinding.tvTdChestIcon2)
        val chestArts = if (isModern) {
            listOf(
                tdBinding.root.findViewById<ImageView>(R.id.iv_td_chest_art_0),
                tdBinding.root.findViewById<ImageView>(R.id.iv_td_chest_art_1),
                tdBinding.root.findViewById<ImageView>(R.id.iv_td_chest_art_2),
            )
        } else {
            emptyList()
        }
        val isFinal = state.phase in setOf(DivePhase.TRAPPED, DivePhase.CASHED_OUT, DivePhase.JACKPOT)
        val optIdleBg = if (isModern) R.drawable.bg_td_chest_card_idle else ctx.resolveAttrRes(R.attr.hqOptionIdleBg, R.drawable.bg_option_idle)
        val optCorrectBg = if (isModern) R.drawable.bg_td_chest_card_safe else ctx.resolveAttrRes(R.attr.hqOptionCorrectBg, R.drawable.bg_option_correct)
        val optWrongBg = if (isModern) R.drawable.bg_td_chest_card_trap else ctx.resolveAttrRes(R.attr.hqOptionWrongBg, R.drawable.bg_option_wrong)
        val statPillBg = ctx.resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)

        fun applyChestVisual(idx: Int, emoji: String, modernArtRes: Int, bgRes: Int) {
            if (isModern) {
                chestArts.getOrNull(idx)?.setImageResource(modernArtRes)
            } else {
                chestIcons[idx].text = emoji
            }
            chestCards[idx].setBackgroundResource(bgRes)
        }

        when (state.phase) {
            DivePhase.IDLE -> {
                chestCards.forEachIndexed { idx, card ->
                    card.animate().cancel()
                    card.scaleX = 1f
                    card.scaleY = 1f
                    card.alpha = 1f
                    card.isEnabled = true
                    applyChestVisual(idx, "🎁", R.drawable.art_td_chest_closed, optIdleBg)
                }
                if (isNewTransition && !reducedMotion) {
                    stopTreasureDiveIdleAnimations(tdBinding)
                    chestCards.forEachIndexed { idx, card ->
                        card.rotation = -2.0f
                        val anim = ObjectAnimator.ofFloat(card, View.ROTATION, -2.0f, 2.0f).apply {
                            duration = 950L
                            repeatMode = ValueAnimator.REVERSE
                            repeatCount = ValueAnimator.INFINITE
                            startDelay = idx * 150L
                            start()
                        }
                        tdIdleAnimators.add(anim)
                    }
                } else if (reducedMotion) {
                    stopTreasureDiveIdleAnimations(tdBinding)
                }
            }

            DivePhase.REVEAL_SAFE -> {
                stopTreasureDiveIdleAnimations(tdBinding)
                chestCards.forEachIndexed { idx, card ->
                    card.animate().cancel()
                    card.isEnabled = false
                    card.scaleX = 1f
                    card.scaleY = 1f
                    when (idx) {
                        state.pickedChestIndex -> {
                            applyChestVisual(idx, "💎", R.drawable.art_td_chest_open_gem, optCorrectBg)
                            card.alpha = 1f
                            if (isNewTransition && !reducedMotion) {
                                card.animate()
                                    .scaleX(0.9f)
                                    .scaleY(0.9f)
                                    .setDuration(80L)
                                    .withEndAction {
                                        card.animate()
                                            .scaleX(1.14f)
                                            .scaleY(1.14f)
                                            .setDuration(160L)
                                            .setInterpolator(OvershootInterpolator(2f))
                                            .withEndAction {
                                                card.animate()
                                                    .scaleX(1f)
                                                    .scaleY(1f)
                                                    .setDuration(120L)
                                                    .start()
                                            }
                                            .start()
                                    }
                                    .start()
                            }
                        }
                        state.revealedTrapIndex -> {
                            applyChestVisual(idx, "💣", R.drawable.art_td_chest_open_trap, optWrongBg)
                            card.alpha = 0.62f
                        }
                        else -> {
                            applyChestVisual(idx, "💎", R.drawable.art_td_chest_open_gem, optIdleBg)
                            card.alpha = 0.62f
                        }
                    }
                }
                if (isNewTransition) {
                    appContainer.soundPlayer.play(Sfx.CHEST_OPEN)
                    HapticHelper.light(tdBinding.root, settings)
                    val rewardText = state.lastFloorRewardText
                    val pickedIdx = state.pickedChestIndex
                    if (!rewardText.isNullOrBlank() && pickedIdx != null && !reducedMotion) {
                        val rowWidth = tdBinding.layoutTdChests.width.takeIf { it > 0 }?.toFloat()
                            ?: (300f * density)
                        val offsetX = (pickedIdx - 1) * (rowWidth / 3f)
                        tdBinding.tvTdRewardPopup.animate().cancel()
                        tdBinding.tvTdRewardPopup.text = rewardText
                        tdBinding.tvTdRewardPopup.translationX = offsetX
                        tdBinding.tvTdRewardPopup.translationY = 0f
                        tdBinding.tvTdRewardPopup.alpha = 1f
                        tdBinding.tvTdRewardPopup.animate()
                            .translationY(-48f * density)
                            .alpha(0f)
                            .setDuration(700L)
                            .start()
                    }
                }
            }

            DivePhase.CLOSING -> {
                stopTreasureDiveIdleAnimations(tdBinding)
                chestCards.forEachIndexed { idx, card ->
                    card.animate().cancel()
                    card.isEnabled = false
                    if (isNewTransition && !reducedMotion) {
                        card.animate()
                            .scaleX(0f)
                            .setDuration(110L)
                            .withEndAction {
                                applyChestVisual(idx, "🎁", R.drawable.art_td_chest_closed, optIdleBg)
                                card.alpha = 1f
                                card.animate()
                                    .scaleX(1f)
                                    .setDuration(110L)
                                    .start()
                            }
                            .start()
                    } else {
                        applyChestVisual(idx, "🎁", R.drawable.art_td_chest_closed, optIdleBg)
                        card.alpha = 1f
                        card.scaleX = 1f
                        card.scaleY = 1f
                    }
                }
            }

            DivePhase.TRAPPED -> {
                stopTreasureDiveIdleAnimations(tdBinding)
                chestCards.forEachIndexed { idx, card ->
                    card.animate().cancel()
                    card.isEnabled = false
                    card.scaleX = 1f
                    card.scaleY = 1f
                    if (idx == state.pickedChestIndex || idx == state.revealedTrapIndex) {
                        applyChestVisual(idx, "💥", R.drawable.art_td_chest_open_trap, optWrongBg)
                        card.alpha = 1f
                        if (isNewTransition && !reducedMotion) {
                            card.animate()
                                .scaleX(1.26f)
                                .scaleY(1.26f)
                                .setDuration(130L)
                                .withEndAction {
                                    card.animate()
                                        .scaleX(1f)
                                        .scaleY(1f)
                                        .setDuration(130L)
                                        .start()
                                }
                                .start()
                        }
                    } else {
                        applyChestVisual(idx, "💎", R.drawable.art_td_chest_open_gem, optIdleBg)
                        card.alpha = 0.6f
                    }
                }
                if (isNewTransition) {
                    appContainer.soundPlayer.play(Sfx.TRAP_BOOM)
                    HapticHelper.error(tdBinding.root, settings)
                    if (!reducedMotion) {
                        ObjectAnimator.ofFloat(
                            tdBinding.tdSheetRoot,
                            View.TRANSLATION_X,
                            0f, -14f * density, 14f * density, -10f * density, 10f * density, -5f * density, 5f * density, 0f,
                        ).apply {
                            duration = 380L
                            start()
                        }
                        tdBinding.tvTdMessage.setBackgroundResource(optWrongBg)
                        tdBinding.tvTdMessage.postDelayed({
                            if (treasureDiveBottomSheet?.isShowing == true) {
                                tdBinding.tvTdMessage.setBackgroundResource(statPillBg)
                            }
                        }, 200L)
                    }
                }
            }

            DivePhase.JACKPOT, DivePhase.CASHED_OUT -> {
                stopTreasureDiveIdleAnimations(tdBinding)
                chestCards.forEachIndexed { idx, card ->
                    card.animate().cancel()
                    card.isEnabled = false
                    card.scaleX = 1f
                    card.scaleY = 1f
                    when (idx) {
                        state.revealedTrapIndex -> {
                            applyChestVisual(idx, "💣", R.drawable.art_td_chest_open_trap, optWrongBg)
                            card.alpha = 0.62f
                        }
                        state.pickedChestIndex -> {
                            applyChestVisual(idx, "💎", R.drawable.art_td_chest_open_gem, optCorrectBg)
                            card.alpha = 1f
                        }
                        else -> {
                            applyChestVisual(idx, "💎", R.drawable.art_td_chest_open_gem, optIdleBg)
                            card.alpha = 0.8f
                        }
                    }
                }
                if (isNewTransition) {
                    appContainer.soundPlayer.play(
                        if (state.phase == DivePhase.JACKPOT) Sfx.WIN else Sfx.COIN
                    )
                    HapticHelper.success(tdBinding.root, settings)
                }
            }
        }

        if (!isFinal) {
            tdBinding.btnTdCashout.visibility = View.VISIBLE
            tdBinding.btnTdCashout.isEnabled =
                state.clearedFloors > 0 && state.phase in setOf(DivePhase.IDLE, DivePhase.REVEAL_SAFE)
            tdBinding.btnTdCashout.text = when {
                isModern && state.currentPayoutCoins > 0 ->
                    "Cash Out (+${state.currentPayoutCoins} Coins & +${state.currentAffectionReward.toInt()} Bond)"
                state.currentPayoutCoins > 0 ->
                    "💰 Cash Out (+${state.currentPayoutCoins} 🪙 & +${state.currentAffectionReward.toInt()} ❤️)"
                else -> "Open a Floor 1 chest first"
            }
            tdBinding.btnTdDiveAgain.visibility = View.GONE
            tdBinding.btnTdClose.text = if (state.currentPayoutCoins > 0) "Leave" else "Cancel"
        } else {
            tdBinding.btnTdCashout.visibility = View.GONE
            tdBinding.btnTdDiveAgain.visibility = View.VISIBLE
            val canAfford = state.remainingCoins >= state.stakeCoins
            tdBinding.btnTdDiveAgain.isEnabled = canAfford
            tdBinding.btnTdDiveAgain.text = when {
                isModern && canAfford -> "Dive Again (10 Coins)"
                isModern -> "Need 10 Coins"
                canAfford -> "🔄 Dive Again (10 🪙)"
                else -> "Need 10 🪙"
            }
            tdBinding.btnTdClose.text = "Close"
        }
    }

    private fun showPetInventorySheet() {
        petInventoryBottomSheet?.dismiss()
        val sheet = BottomSheetDialog(requireContext())
        sheet.applyModernSheetChrome()
        val sheetRoot = layoutInflater.inflate(
            if (requireContext().isModernTheme()) R.layout.sheet_pet_inventory_modern else R.layout.sheet_pet_inventory,
            null,
            false,
        )
        val sheetBinding = SheetPetInventoryBinding.bind(sheetRoot)
        sheet.setContentView(sheetBinding.root)
        sheetBinding.btnClosePetInventory.attachSpringPress(appContainer.engineSettingsManager)

        val adapter = PetAdapter { selectedPet ->
            viewModel.equipPet(selectedPet.id)
            sheet.dismiss()
        }
        sheetBinding.rvInventoryPets.layoutManager = LinearLayoutManager(requireContext())
        sheetBinding.rvInventoryPets.adapter = adapter

        val currentPets = viewModel.petList.value
        val count = currentPets.size
        val countLabel = "$count Spirit${if (count == 1) "" else "s"}"
        sheetBinding.tvSheetInventoryCount.text = countLabel
        sheetBinding.tvSheetInventoryEmpty.visibility =
            if (currentPets.isEmpty()) View.VISIBLE else View.GONE
        sheetBinding.rvInventoryPets.visibility =
            if (currentPets.isEmpty()) View.GONE else View.VISIBLE
        adapter.submitList(currentPets)

        inventorySheetAdapter = adapter
        inventorySheetCountView = sheetBinding.tvSheetInventoryCount

        sheetBinding.btnClosePetInventory.setOnClickListener {
            sheet.dismiss()
        }
        sheet.setOnDismissListener {
            if (inventorySheetAdapter === adapter) {
                inventorySheetAdapter = null
            }
            if (inventorySheetCountView === sheetBinding.tvSheetInventoryCount) {
                inventorySheetCountView = null
            }
            if (petInventoryBottomSheet === sheet) {
                petInventoryBottomSheet = null
            }
        }

        petInventoryBottomSheet = sheet
        sheet.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        petFloatAnimator?.cancel()
        petFloatAnimator = null
        actionAnimJob?.cancel()
        actionAnimJob = null
        isPlayingActionRow = false
        spriteAnimator?.stop()
        spriteAnimator = null
        petInventoryBottomSheet?.dismiss()
        petInventoryBottomSheet = null
        inventorySheetAdapter = null
        inventorySheetCountView = null
        playPickerBottomSheet?.dismiss()
        playPickerBottomSheet = null
        bjDealerPetAnimator?.stop()
        bjDealerPetAnimator = null
        blackjackBottomSheet?.dismiss()
        blackjackBottomSheet = null
        tdIdleAnimators.forEach { it.cancel() }
        tdIdleAnimators.clear()
        treasureDiveBottomSheet?.dismiss()
        treasureDiveBottomSheet = null
        feedSheetAnimators.forEach { it.stop() }
        feedSheetAnimators.clear()
        feedBottomSheet?.dismiss()
        feedBottomSheet = null
        _binding = null
    }
}
