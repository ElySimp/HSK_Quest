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
import com.faldo.hsk_quest.util.HapticHelper
import com.faldo.hsk_quest.util.Sfx
import com.faldo.hsk_quest.util.SpriteAnimator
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
    private var actionAnimJob: Job? = null
    private var isPlayingActionRow: Boolean = false
    private var tapSpeechIndex: Int = 0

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
        _binding = FragmentPetBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupButtons()
        observeViewModel()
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
                            binding.tvPetPlayerHp.text = "❤️ ${player.stats.hp}/${player.stats.maxHp}"
                            binding.tvPetCoins.text = "🪙 %,d".format(player.stats.coins)
                            binding.tvPetDiamonds.text = "💎 %,d".format(player.stats.diamonds)
                        }
                    }
                }

                launch {
                    viewModel.foodBag.collect { bag ->
                        val totalDishes = bag.sumOf { it.quantity }
                        if (totalDishes > 0) {
                            binding.btnFeedPet.text = "🦴 Feed ($totalDishes)"
                            binding.tvFoodBagSubtitle.text =
                                "🎮 Treasure Dive or Blackjack · 🎒 Bag: $totalDishes treat(s) ready!"
                        } else {
                            binding.btnFeedPet.text = "🦴 Feed"
                            binding.tvFoodBagSubtitle.text =
                                "🎮 Treasure Dive or Blackjack · 🎒 Bag: 0 treats (Quick-buy bone 15 🪙)"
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
            spriteAnimator?.stop()
            spriteAnimator = null
            binding.layoutNoPet.visibility = View.VISIBLE
            binding.layoutHasPet.visibility = View.GONE
            return
        }

        binding.layoutNoPet.visibility = View.GONE
        binding.layoutHasPet.visibility = View.VISIBLE

        binding.tvPetName.text = pet.name

        val (rarityStr, rarityColorRes, stageBorderRes) = when (pet.rarity.lowercase()) {
            "secret" -> Triple("🔮 Secret", R.color.hq_crimson, R.drawable.bg_card_gold_border)
            "legendary" -> Triple("🟡 Legendary", R.color.hq_gold, R.drawable.bg_card_gold_border)
            "epic" -> Triple("🟣 Epic", R.color.hq_violet, R.drawable.bg_card_epic_border)
            "rare" -> Triple("🔵 Rare", R.color.hq_sky, R.drawable.bg_card_rare_border)
            else -> Triple("🟢 Common", R.color.hq_jade, R.drawable.bg_card_common_border)
        }
        binding.tvPetRarity.text = rarityStr
        binding.tvPetRarity.setTextColor(ContextCompat.getColor(requireContext(), rarityColorRes))
        binding.cardPetStage.setBackgroundResource(stageBorderRes)

        val buffSpec = PetBuffCatalog.resolveSpec(pet)
        binding.tvPetBuff.text = if (pet.isSleeping) {
            "💤 Buff Resting (Feed ≥ 25 ❤️): ${buffSpec.title} — ${buffSpec.summary}"
        } else {
            "✨ ${buffSpec.title}: ${buffSpec.summary}"
        }
        binding.tvPetBuff.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (pet.isSleeping) R.color.hq_crimson else R.color.hq_jade,
            )
        )

        val affVal = pet.affection.toInt().coerceIn(0, 100)
        binding.tvAffectionVal.text = "$affVal / 100"
        binding.progressAffection.progress = affVal

        if (pet.isSleeping) {
            binding.tvPetMood.text = "💤 Sleeping soundly... (Feed ≥ 25 Affection to awaken buff)"
            binding.tvPetMood.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.hq_crimson)
            )
        } else {
            binding.tvPetMood.text = "✨ Feeling energetic and happy!"
            binding.tvPetMood.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.hq_jade)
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
        val sheet = BottomSheetDialog(requireContext())
        val pickerBinding = SheetPlayPickerBinding.inflate(layoutInflater)
        sheet.setContentView(pickerBinding.root)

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

        val sheet = BottomSheetDialog(requireContext())
        val bjBinding = SheetBlackjackGameBinding.inflate(layoutInflater)
        sheet.setContentView(bjBinding.root)

        val petName = viewModel.activePet.value?.name ?: "Companion"
        bjBinding.tvBjDealerLabel.text = "$petName's Hand"

        var lastSettledTokenOrStatus: String? = null
        var prevPlayerCardCount = 0
        var prevDealerCardCount = 0
        var wasDealerHoleHidden = false

        val collectJob = viewLifecycleOwner.lifecycleScope.launch {
            launch {
                viewModel.player.collect { player ->
                    val coins = player?.stats?.coins ?: 0
                    bjBinding.tvBjCoins.text = "🪙 %,d".format(coins)
                    val busy = viewModel.isBlackjackBusy.value
                    val canAfford = coins >= 5
                    bjBinding.btnBjPlayAgain.isEnabled = !busy && canAfford
                    bjBinding.btnBjPlayAgain.text = if (canAfford) "🔄 Deal Again (5 🪙)" else "Need 5 🪙"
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
        val settings = appContainer.engineSettingsManager
        val reducedMotion = settings.reducedMotionEnabled.value

        bjBinding.tvBjCoins.text = "🪙 %,d".format(state.remainingCoins)
        bjBinding.tvBjPlayerScore.text = "Score: ${state.playerScore}"
        val dealerHasHidden = state.dealerCards.any { it == "??" }
        bjBinding.tvBjDealerScore.text = if (dealerHasHidden) {
            "Showing: ${state.dealerScore} + ?"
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
            "player_win" -> R.color.hq_gold
            "push" -> R.color.hq_sky
            "pet_win", "player_bust" -> R.color.hq_crimson
            else -> R.color.hq_text_primary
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
        val density = resources.displayMetrics.density
        container.removeAllViews()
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
                    if (isHidden) R.drawable.bg_stat_box else R.drawable.bg_card_raised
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
        val sheet = BottomSheetDialog(ctx)

        fun dp(value: Int): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()

        val rootScroll = ScrollView(ctx).apply {
            isFillViewport = true
            setBackgroundResource(R.drawable.bg_card_raised)
        }

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(20), dp(20), dp(24))
        }

        val handle = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(4)).apply {
                bottomMargin = dp(14)
            }
            setBackgroundResource(R.drawable.bg_card)
        }
        container.addView(handle)

        val petName = viewModel.activePet.value?.name ?: "Companion"
        val tvTitle = TextView(ctx).apply {
            text = "🦴 Choose Treat for $petName"
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        container.addView(tvTitle)

        val tvSub = TextView(ctx).apply {
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_secondary))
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
            text = "🦴 Quick Buy & Feed Crispy Spirit Bone (15 🪙 · +15 ❤️)"
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_bg_deep))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(ctx, R.color.hq_gold)
            )
            cornerRadius = dp(14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6)
            }
            setOnClickListener {
                viewModel.feedPet("quick_snack")
            }
        }
        container.addView(btnQuickSnack)

        val btnVisitShop = MaterialButton(ctx).apply {
            isAllCaps = false
            text = "🛒 Visit Merchant Shop"
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(ctx, R.color.hq_surface)
            )
            strokeColor = ColorStateList.valueOf(
                ContextCompat.getColor(ctx, R.color.hq_stroke_gold)
            )
            strokeWidth = dp(1)
            cornerRadius = dp(14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6)
            }
            setOnClickListener {
                sheet.dismiss()
                findNavController().navigate(R.id.shopFragment)
            }
        }
        container.addView(btnVisitShop)

        val btnCloseFeed = MaterialButton(ctx).apply {
            isAllCaps = false
            text = "Done"
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_secondary))
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(ctx, R.color.hq_surface_high)
            )
            cornerRadius = dp(14)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6)
            }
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

            tvSub.text = if (isFull) {
                "❤️ Max Affection Reached (100 / 100) · Bag: $totalDishes treat(s)"
            } else {
                "❤️ Affection: ${currentAffection.toInt()}/100 · 🎒 Bag: $totalDishes treat(s)"
            }
            tvSub.setTextColor(
                ContextCompat.getColor(ctx, if (isFull) R.color.hq_jade else R.color.hq_text_secondary)
            )

            btnQuickSnack.isEnabled = !busy && !isFull
            btnQuickSnack.alpha = if (btnQuickSnack.isEnabled) 1.0f else 0.5f
            btnQuickSnack.text = when {
                isFull -> "❤️ Companion Affection Full (100/100)"
                busy -> "🦴 Feeding..."
                else -> "🦴 Quick Buy & Feed Crispy Spirit Bone (15 🪙 · +15 ❤️)"
            }

            feedSheetAnimators.forEach { it.stop() }
            feedSheetAnimators.clear()
            bagListContainer.removeAllViews()

            if (bagItems.isEmpty()) {
                val tvEmpty = TextView(ctx).apply {
                    text = "Your treat bag is empty!\nUse Quick Crispy Spirit Bone below or visit the Merchant Shop."
                    setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_muted))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.bg_card)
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
                    val statSummary = if (hp > 0) "+$aff ❤️ · +$hp HP" else "+$aff ❤️ Affection"

                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setBackgroundResource(R.drawable.bg_card)
                        val pad = dp(10)
                        setPadding(pad, pad, pad, pad)
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                        ).apply {
                            bottomMargin = dp(8)
                        }
                    }

                    val iconBox = FrameLayout(ctx).apply {
                        setBackgroundResource(R.drawable.bg_stat_box)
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
                            layoutParams = FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER)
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
                            text = icon
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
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
                        setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        typeface = Typeface.DEFAULT_BOLD
                    }
                    val tvTreatStat = TextView(ctx).apply {
                        text = statSummary
                        setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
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
                        setTextColor(ContextCompat.getColor(ctx, R.color.hq_bg_deep))
                        backgroundTintList = ColorStateList.valueOf(
                            ContextCompat.getColor(ctx, R.color.hq_gold)
                        )
                        cornerRadius = dp(10)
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

        val sheet = BottomSheetDialog(requireContext())
        val tdBinding = SheetTreasureDiveBinding.inflate(layoutInflater)
        sheet.setContentView(tdBinding.root)

        var lastTransitionKey: String? = null

        val collectJob = viewLifecycleOwner.lifecycleScope.launch {
            launch {
                viewModel.player.collect { player ->
                    val coins = player?.stats?.coins ?: 0
                    val st = viewModel.treasureDiveState.value
                    val isFinalOrEmpty = st == null ||
                        st.phase in setOf(DivePhase.TRAPPED, DivePhase.CASHED_OUT, DivePhase.JACKPOT)
                    if (isFinalOrEmpty) {
                        tdBinding.tvTdCoins.text = "🪙 %,d".format(coins)
                    }
                    if (st != null && st.phase in setOf(DivePhase.TRAPPED, DivePhase.CASHED_OUT, DivePhase.JACKPOT)) {
                        val canAfford = coins >= st.stakeCoins
                        tdBinding.btnTdDiveAgain.isEnabled = canAfford
                        tdBinding.btnTdDiveAgain.text = if (canAfford) "🔄 Dive Again (10 🪙)" else "Need 10 🪙"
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
                        tdBinding.tvTdCurrentLoot.text = "Safe: 0 🪙 · +0 ❤️"
                        tdBinding.tvTdNextLoot.text = "Clear Floor 1 for: +12 🪙 & +6 ❤️"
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
        val sizePx = (10 * density).toInt()
        val gapPx = (6 * density).toInt()
        val strokePx = (2 * density).toInt().coerceAtLeast(1)
        val goldColor = ContextCompat.getColor(ctx, R.color.hq_gold)
        val surfaceColor = ContextCompat.getColor(ctx, R.color.hq_surface)
        val strokeColor = ContextCompat.getColor(ctx, R.color.hq_stroke)

        container.removeAllViews()
        val isActiveFloorPhase = state.phase in setOf(DivePhase.IDLE, DivePhase.REVEAL_SAFE, DivePhase.CLOSING)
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
        val settings = appContainer.engineSettingsManager
        val reducedMotion = settings.reducedMotionEnabled.value
        val density = resources.displayMetrics.density

        tdBinding.tvTdCoins.text = "🪙 %,d".format(state.remainingCoins)
        tdBinding.tvTdFloorBadge.text = "Floor ${state.floor} / ${state.maxFloors}"
        renderTreasureDiveFloorDots(tdBinding.layoutTdFloorDots, state)
        tdBinding.tvTdCurrentLoot.text =
            "Safe: ${state.currentPayoutCoins} 🪙 · +${state.currentAffectionReward.toInt()} ❤️"
        tdBinding.tvTdNextLoot.text = when (state.phase) {
            DivePhase.IDLE, DivePhase.REVEAL_SAFE, DivePhase.CLOSING ->
                "Clear Floor ${state.floor} for: +${state.nextPayoutCoins} 🪙 & +${state.nextAffectionReward.toInt()} ❤️ (1 Trap hidden!)"
            DivePhase.JACKPOT -> "👑 Cleared all ${state.maxFloors} floors!"
            DivePhase.CASHED_OUT -> "💰 Escaped safely with your treasure!"
            DivePhase.TRAPPED -> "💥 The Dragon's Trap snapped!"
        }
        tdBinding.tvTdMessage.text = state.message

        val msgColor = when (state.phase) {
            DivePhase.JACKPOT, DivePhase.CASHED_OUT, DivePhase.REVEAL_SAFE -> R.color.hq_jade
            DivePhase.TRAPPED -> R.color.hq_crimson
            DivePhase.IDLE, DivePhase.CLOSING -> R.color.hq_text_primary
        }
        tdBinding.tvTdMessage.setTextColor(ContextCompat.getColor(ctx, msgColor))

        val chestCards = listOf(tdBinding.btnTdChest0, tdBinding.btnTdChest1, tdBinding.btnTdChest2)
        val chestIcons = listOf(tdBinding.tvTdChestIcon0, tdBinding.tvTdChestIcon1, tdBinding.tvTdChestIcon2)
        val isFinal = state.phase in setOf(DivePhase.TRAPPED, DivePhase.CASHED_OUT, DivePhase.JACKPOT)

        when (state.phase) {
            DivePhase.IDLE -> {
                chestCards.forEachIndexed { idx, card ->
                    card.animate().cancel()
                    card.scaleX = 1f
                    card.scaleY = 1f
                    card.alpha = 1f
                    card.isEnabled = true
                    chestIcons[idx].text = "🎁"
                    card.setBackgroundResource(R.drawable.bg_option_idle)
                }
                if (isNewTransition && !reducedMotion) {
                    stopTreasureDiveIdleAnimations(tdBinding)
                    chestCards.forEachIndexed { idx, card ->
                        card.rotation = -2.5f
                        val anim = ObjectAnimator.ofFloat(card, View.ROTATION, -2.5f, 2.5f).apply {
                            duration = 900L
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
                            chestIcons[idx].text = "💎"
                            card.setBackgroundResource(R.drawable.bg_option_correct)
                            card.alpha = 1f
                            if (isNewTransition && !reducedMotion) {
                                card.animate()
                                    .scaleX(0.88f)
                                    .scaleY(0.88f)
                                    .setDuration(80L)
                                    .withEndAction {
                                        card.animate()
                                            .scaleX(1.18f)
                                            .scaleY(1.18f)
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
                            chestIcons[idx].text = "💣"
                            card.setBackgroundResource(R.drawable.bg_option_wrong)
                            card.alpha = 0.6f
                        }
                        else -> {
                            chestIcons[idx].text = "💎"
                            card.setBackgroundResource(R.drawable.bg_option_idle)
                            card.alpha = 0.6f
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
                                chestIcons[idx].text = "🎁"
                                card.setBackgroundResource(R.drawable.bg_option_idle)
                                card.alpha = 1f
                                card.animate()
                                    .scaleX(1f)
                                    .setDuration(110L)
                                    .start()
                            }
                            .start()
                    } else {
                        chestIcons[idx].text = "🎁"
                        card.setBackgroundResource(R.drawable.bg_option_idle)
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
                        chestIcons[idx].text = "💥"
                        card.setBackgroundResource(R.drawable.bg_option_wrong)
                        card.alpha = 1f
                        if (isNewTransition && !reducedMotion) {
                            card.animate()
                                .scaleX(1.35f)
                                .scaleY(1.35f)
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
                        chestIcons[idx].text = "💎"
                        card.setBackgroundResource(R.drawable.bg_option_idle)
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
                        tdBinding.tvTdMessage.setBackgroundResource(R.drawable.bg_option_wrong)
                        tdBinding.tvTdMessage.postDelayed({
                            if (treasureDiveBottomSheet?.isShowing == true) {
                                tdBinding.tvTdMessage.setBackgroundResource(R.drawable.bg_stat_box)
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
                            chestIcons[idx].text = "💣"
                            card.setBackgroundResource(R.drawable.bg_option_wrong)
                            card.alpha = 0.6f
                        }
                        state.pickedChestIndex -> {
                            chestIcons[idx].text = "💎"
                            card.setBackgroundResource(R.drawable.bg_option_correct)
                            card.alpha = 1f
                        }
                        else -> {
                            chestIcons[idx].text = "💎"
                            card.setBackgroundResource(R.drawable.bg_option_idle)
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
            tdBinding.btnTdCashout.text = if (state.currentPayoutCoins > 0) {
                "💰 Cash Out (+${state.currentPayoutCoins} 🪙 & +${state.currentAffectionReward.toInt()} ❤️)"
            } else {
                "Open a Floor 1 chest first"
            }
            tdBinding.btnTdDiveAgain.visibility = View.GONE
            tdBinding.btnTdClose.text = if (state.currentPayoutCoins > 0) "Leave" else "Cancel"
        } else {
            tdBinding.btnTdCashout.visibility = View.GONE
            tdBinding.btnTdDiveAgain.visibility = View.VISIBLE
            val canAfford = state.remainingCoins >= state.stakeCoins
            tdBinding.btnTdDiveAgain.isEnabled = canAfford
            tdBinding.btnTdDiveAgain.text = if (canAfford) "🔄 Dive Again (10 🪙)" else "Need 10 🪙"
            tdBinding.btnTdClose.text = "Close"
        }
    }

    private fun showPetInventorySheet() {
        petInventoryBottomSheet?.dismiss()
        val sheet = BottomSheetDialog(requireContext())
        val sheetBinding = SheetPetInventoryBinding.inflate(layoutInflater)
        sheet.setContentView(sheetBinding.root)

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
