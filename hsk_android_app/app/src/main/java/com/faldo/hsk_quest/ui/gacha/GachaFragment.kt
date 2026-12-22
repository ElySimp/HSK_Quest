package com.faldo.hsk_quest.ui.gacha

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.GachaMultiPullResponse
import com.faldo.hsk_quest.data.model.GachaPullResponse
import com.faldo.hsk_quest.data.model.GachaRatesResponse
import com.faldo.hsk_quest.databinding.DialogGachaRatesBinding
import com.faldo.hsk_quest.databinding.DialogMultiSummonRevealBinding
import com.faldo.hsk_quest.databinding.DialogSummonRevealBinding
import com.faldo.hsk_quest.databinding.FragmentGachaBinding
import com.faldo.hsk_quest.databinding.ItemGachaUnitCardBinding
import com.faldo.hsk_quest.engine.PetBuffCatalog
import com.faldo.hsk_quest.ui.theme.ModernDialogHelper
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ModernMotion.startModernFloat
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.rarityCardRes
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrRes
import com.faldo.hsk_quest.util.Sfx
import com.faldo.hsk_quest.util.SpriteAnimator
import com.faldo.hsk_quest.util.UiLocaleMapper
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.showHqToast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Celestial Summoning Shrine UI.
 * Displays live drop rates, interactive featured spirit previews backed by PetBuffCatalog,
 * summoning rituals, and rarity-styled 1x / 10x reveal dialogs.
 */
class GachaFragment : Fragment() {

    private var _binding: FragmentGachaBinding? = null
    private val binding get() = _binding!!

    private val viewModel: GachaViewModel by viewModels {
        GachaViewModel.factory(
            appContainer.gachaRepository,
            appContainer.playerRepository,
            appContainer.petRepository,
            appContainer.networkMonitor,
        )
    }

    private var bannerAnimator: SpriteAnimator? = null
    private var altarFloatAnimator: ObjectAnimator? = null
    private var activePreviewPetType: String? = null
    private var activeRevealAnimator: SpriteAnimator? = null
    private var ritualPulseAnimator: AnimatorSet? = null
    private var confirmPullDialog: androidx.appcompat.app.AlertDialog? = null
    private var ratesDialog: androidx.appcompat.app.AlertDialog? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_gacha_modern
        } else {
            R.layout.fragment_gacha
        }
        val root = inflater.inflate(layoutRes, container, false)
        _binding = FragmentGachaBinding.bind(root)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        binding.btnPrevFeatured.setOnClickListener { viewModel.prevFeatured() }
        binding.btnNextFeatured.setOnClickListener { viewModel.nextFeatured() }
        binding.btnPullSingle.setOnClickListener { confirmPull(count = 1) }
        binding.btnPullTen.setOnClickListener { confirmPull(count = 10) }
        binding.btnGachaRates.setOnClickListener { showRatesDialog(viewModel.rates.value) }
        binding.gachaRoot.applyModernFloatingDockPadding()

        val settings = appContainer.engineSettingsManager
        listOf(
            binding.btnPrevFeatured,
            binding.btnNextFeatured,
            binding.btnPullSingle,
            binding.btnPullTen,
            binding.btnGachaRates,
            binding.btnGoPetSanctuary,
        ).forEach { it.attachSpringPress(settings) }

        binding.btnGoPetSanctuary.setOnClickListener {
            val navOptions = androidx.navigation.NavOptions.Builder()
                .setLaunchSingleTop(true)
                .setPopUpTo(R.id.homeFragment, false)
                .setEnterAnim(R.anim.slide_in_left_fade)
                .setExitAnim(R.anim.slide_out_right_fade)
                .setPopEnterAnim(R.anim.slide_in_right_fade)
                .setPopExitAnim(R.anim.slide_out_left_fade)
                .build()
            findNavController().navigate(R.id.petFragment, null, navOptions)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val isModern = requireContext().isModernTheme()
                launch {
                    viewModel.diamonds.collect { balance ->
                        binding.tvGachaDiamonds.text = if (isModern) "%,d".format(balance) else "💎 %,d".format(balance)
                    }
                }

                launch {
                    viewModel.rates.collect { rates ->
                        if (!viewModel.isLoading.value) {
                            renderPullButtonsIdle(rates)
                        }
                    }
                }

                launch {
                    combine(viewModel.featuredIndex, viewModel.rates) { index, rates ->
                        index to rates
                    }.collect { (index, rates) ->
                        renderFeaturedShowcase(index, rates)
                    }
                }

                launch {
                    viewModel.summoningMode.collect { mode ->
                        when (mode) {
                            1 -> binding.tvSummonStatus.text = if (isModern) {
                                getString(R.string.gacha_channeling_1)
                            } else {
                                "✨ ${getString(R.string.gacha_channeling_1)}"
                            }
                            10 -> binding.tvSummonStatus.text = if (isModern) {
                                getString(R.string.gacha_channeling_10)
                            } else {
                                "🌟 ${getString(R.string.gacha_channeling_10)}"
                            }
                        }
                    }
                }

                launch {
                    viewModel.isLoading.collect { loading ->
                        binding.btnPullSingle.isEnabled = !loading
                        binding.btnPullTen.isEnabled = !loading
                        if (loading) {
                            binding.layoutFeaturedDots.visibility = View.GONE
                            binding.layoutSummonRitual.visibility = View.VISIBLE
                            binding.btnPullSingle.text = if (isModern) getString(R.string.gacha_summoning) else "✨ ${getString(R.string.gacha_summoning)}"
                            binding.btnPullTen.text = if (isModern) getString(R.string.gacha_summoning) else "✨ ${getString(R.string.gacha_summoning)}"
                            startRitualPulseAnimation()
                        } else {
                            stopRitualPulseAnimation()
                            binding.layoutSummonRitual.visibility = View.GONE
                            binding.layoutFeaturedDots.visibility = View.VISIBLE
                            renderPullButtonsIdle(viewModel.rates.value)
                        }
                    }
                }

                launch {
                    viewModel.singleSummonResult.collect { result ->
                        showSummonRevealDialog(result)
                    }
                }

                launch {
                    viewModel.multiSummonResult.collect { result ->
                        showMultiSummonDialog(result)
                    }
                }

                launch {
                    viewModel.feedbackMessage.collect { msg ->
                        showHqToast(msg)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadBalance()
    }

    private fun confirmPull(count: Int) {
        if (viewModel.isLoading.value) return
        if (!appContainer.networkMonitor.isOnline()) {
            showHqToast(getString(R.string.gacha_offline_toast))
            return
        }
        val rates = viewModel.rates.value
        val cost = if (count == 10) rates.costTen else rates.costSingle
        val balance = viewModel.diamonds.value
        if (balance < cost) {
            if (count == 10) viewModel.pullTen() else viewModel.pullSingle()
            return
        }
        confirmPullDialog?.dismiss()
        val isModern = requireContext().isModernTheme()
        val countLabel = getString(if (count == 10) R.string.gacha_10_spirits else R.string.gacha_1_spirit)
        val balStr = "%,d".format(balance)
        val dialog = ModernDialogHelper.createConfirmDialog(
            context = requireContext(),
            title = getString(if (count == 10) R.string.gacha_confirm_10 else R.string.gacha_confirm_1),
            message = getString(R.string.gacha_confirm_msg_fmt, cost, countLabel, balStr),
            positiveText = getString(R.string.gacha_summon_cta_fmt, cost),
            negativeText = getString(R.string.common_cancel),
            iconRes = R.drawable.ic_modern_gem_faceted,
            onPositive = {
                if (count == 10) viewModel.pullTen() else viewModel.pullSingle()
            },
        )
        dialog.setOnDismissListener {
            if (confirmPullDialog === dialog) confirmPullDialog = null
        }
        confirmPullDialog = dialog
        dialog.show()
    }

    private fun renderPullButtonsIdle(rates: GachaRatesResponse) {
        val singleCost = rates.costSingle
        val tenCost = rates.costTen
        val saved = (singleCost * 10 - tenCost).coerceAtLeast(0)
        if (requireContext().isModernTheme()) {
            binding.btnPullSingle.text = getString(R.string.gacha_pull_1_fmt, singleCost)
            binding.btnPullTen.text = getString(R.string.gacha_pull_10_fmt, tenCost)
        } else {
            binding.btnPullSingle.text = "✨ 1x Summon\n$singleCost 💎"
            binding.btnPullTen.text = if (saved > 0) {
                "🌟 10x Summon\n$tenCost 💎 (Save $saved!)"
            } else {
                "🌟 10x Summon\n$tenCost 💎"
            }
        }
    }

    private fun renderFeaturedShowcase(index: Int, rates: GachaRatesResponse) {
        val spirits = viewModel.featuredSpirits
        if (spirits.isEmpty()) return
        val safeIndex = index.coerceIn(spirits.indices)
        val featured = spirits[safeIndex]
        val spec = PetBuffCatalog.resolveSpec(featured.petType)
        val tierRate = when (spec.rarity.lowercase()) {
            "secret" -> rates.secretRate
            "legendary" -> rates.legendaryRate
            "epic" -> rates.epicRate
            "rare" -> rates.rareRate
            else -> rates.commonRate
        }

        val ctx = requireContext()
        binding.cardFeaturedBanner.setBackgroundResource(getRarityBorderDrawable(spec.rarity))
        binding.tvFeaturedRarityPill.text = "${UiLocaleMapper.rarityLabel(ctx, spec.rarity)} · ${formatPercent(tierRate)}"
        binding.tvFeaturedRarityPill.setTextColor(getRarityColor(spec.rarity))
        val dispName = UiLocaleMapper.petSpeciesName(ctx, featured.petType, featured.displayName)
        binding.tvFeaturedName.text = "$dispName • ${featured.chineseName}"
        binding.tvFeaturedBuffTitle.text = getString(
            R.string.gacha_blessing_fmt,
            UiLocaleMapper.petBuffTitle(ctx, featured.petType),
        )
        binding.tvFeaturedBuffSummary.text = UiLocaleMapper.petBuffSummary(ctx, featured.petType)

        if (activePreviewPetType != featured.petType) {
            activePreviewPetType = featured.petType
            val drawableRes = SpriteAnimator.resolvePetDrawable(
                requireContext(),
                featured.petType,
                featured.spriteKey,
            )
            val sampleFrame = SpriteAnimator.extractFrame(requireContext(), drawableRes, 3, 4, 0, 0)
            appContainer.ambientMoodStore.updateFromRarity(spec.rarity, sampleFrame)
            if (altarFloatAnimator == null) {
                altarFloatAnimator = binding.ivAltarPreview.startModernFloat(appContainer.engineSettingsManager)
            }
            bannerAnimator?.stop()
            bannerAnimator = SpriteAnimator.startAnimation(
                imageView = binding.ivAltarPreview,
                drawableRes = drawableRes,
                rows = 3,
                cols = 4,
                targetRow = 0,
                frameCount = 4,
                fps = 5,
            )
        }

        renderFeaturedDots(spirits.size, safeIndex)
    }

    private fun renderFeaturedDots(totalCount: Int, selectedIndex: Int) {
        val container = binding.layoutFeaturedDots
        container.removeAllViews()
        val density = resources.displayMetrics.density
        val selectedDotBg = requireContext().resolveAttrRes(R.attr.hqCardFeaturedBg, R.drawable.bg_card_gold_border)
        val idleDotBg = requireContext().resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)
        for (i in 0 until totalCount) {
            val isSelected = i == selectedIndex
            val wrapper = android.widget.FrameLayout(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(
                    (24 * density).toInt(),
                    (24 * density).toInt(),
                ).apply {
                    marginEnd = if (i < totalCount - 1) (2 * density).toInt() else 0
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { viewModel.selectFeatured(i) }
            }
            val dot = View(requireContext()).apply {
                val widthDp = if (isSelected) 18 else 8
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    (widthDp * density).toInt(),
                    (8 * density).toInt(),
                    android.view.Gravity.CENTER,
                )
                setBackgroundResource(
                    if (isSelected) selectedDotBg else idleDotBg
                )
                alpha = if (isSelected) 1.0f else 0.55f
            }
            wrapper.addView(dot)
            container.addView(wrapper)
        }
    }

    private fun showRatesDialog(rates: GachaRatesResponse) {
        ratesDialog?.dismiss()
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val ratesRoot = layoutInflater.inflate(
            if (isModern) R.layout.dialog_gacha_rates_modern else R.layout.dialog_gacha_rates,
            null,
            false,
        )
        val dialogBinding = DialogGachaRatesBinding.bind(ratesRoot)
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        fun addRateRow(
            label: String,
            pctText: String?,
            colorRes: Int,
            isHeader: Boolean,
        ) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = if (isHeader) dp(12) else dp(4)
                }
                if (!isHeader) {
                    setPadding(dp(20), 0, 0, 0)
                }
            }

            val tvLabel = TextView(ctx).apply {
                text = label
                setTextColor(ContextCompat.getColor(ctx, colorRes))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isHeader) 13.5f else 12f)
                typeface = if (isHeader) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                if (pctText == null && !isHeader) {
                    setTypeface(typeface, Typeface.ITALIC)
                }
            }
            row.addView(tvLabel)

            if (pctText != null) {
                val leader = View(ctx).apply {
                    setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                    setBackgroundResource(R.drawable.bg_dotted_leader)
                    layoutParams = LinearLayout.LayoutParams(0, dp(2), 1f).apply {
                        marginStart = dp(6)
                        marginEnd = dp(6)
                    }
                }
                row.addView(leader)

                val tvVal = TextView(ctx).apply {
                    text = pctText
                    setTextColor(ContextCompat.getColor(ctx, colorRes))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isHeader) 13.5f else 12f)
                    typeface = Typeface.DEFAULT_BOLD
                }
                row.addView(tvVal)
            }

            dialogBinding.llRatesRows.addView(row)
        }

        // Secret Tier
        addRateRow(if (isModern) "SECRET" else "🔮 Secret", formatPercent(rates.secretRate), R.color.hq_crimson, isHeader = true)
        addRateRow("Coming soon", null, R.color.hq_text_muted, isHeader = false)

        // Legendary Tier
        val legList = listOf(
            "Azure Dragon (青龙)",
            "Sacred Qilin (麒麟)",
            "Vermilion Bird (朱雀)",
        )
        addRateRow(if (isModern) "LEGENDARY" else "🟡 Legendary", formatPercent(rates.legendaryRate), R.color.hq_gold, isHeader = true)
        val legPer = formatSpeciesPercent(rates.legendaryRate, legList.size)
        legList.forEach { addRateRow(it, legPer, R.color.hq_text_secondary, isHeader = false) }

        // Epic Tier
        val epicList = listOf(
            "Immortal Fire Crane (火鹤)",
            "Nine-Tail Sky Fox (九尾天狐)",
            "Winged Qiongqi (墨穷奇)",
        )
        addRateRow(if (isModern) "EPIC" else "🟣 Epic", formatPercent(rates.epicRate), R.color.hq_violet, isHeader = true)
        val epicPer = formatSpeciesPercent(rates.epicRate, epicList.size)
        epicList.forEach { addRateRow(it, epicPer, R.color.hq_text_secondary, isHeader = false) }

        // Rare Tier
        val rareList = listOf(
            "Guardian Fu Dog (福狮)",
            "Celestial Sika Deer (梅花鹿)",
            "White Thunder Tiger (雷虎)",
            "Black Tortoise Xuanwu (玄武)",
        )
        addRateRow(if (isModern) "RARE" else "🔵 Rare", formatPercent(rates.rareRate), R.color.hq_sky, isHeader = true)
        val rarePer = formatSpeciesPercent(rates.rareRate, rareList.size)
        rareList.forEach { addRateRow(it, rarePer, R.color.hq_text_secondary, isHeader = false) }

        // Common Tier
        val commonList = listOf(
            "Wood Rat (木鼠)",
            "Stone Rabbit (石兔)",
            "Bamboo Panda (竹熊)",
            "Golden Koi (锦鲤)",
            "Cloud Fox Kit (云狐)",
            "Money Toad (金蟾)",
        )
        addRateRow(if (isModern) "COMMON" else "🟢 Common", formatPercent(rates.commonRate), R.color.hq_jade, isHeader = true)
        val commonPer = formatSpeciesPercent(rates.commonRate, commonList.size)
        commonList.forEach { addRateRow(it, commonPer, R.color.hq_text_secondary, isHeader = false) }

        dialogBinding.tvRatesDuplicateNote.text = if (isModern) {
            "Duplicates grant +15 Bond plus Common 30c · Rare 90c · Epic 200c · Legendary 400g · Secret 1,500g"
        } else {
            "🔄 Duplicate Bonus (+15 ❤️): Common 30🪙 · Rare 90🪙 · Epic 200🪙 · Legendary 400💎 · Secret 1,500💎"
        }

        val dialog = MaterialAlertDialogBuilder(ctx)
            .setView(dialogBinding.root)
            .setCancelable(true)
            .create()
        if (isModern) {
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setDimAmount(0.68f)
            }
        }
        dialogBinding.btnCloseRates.setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener {
            if (ratesDialog === dialog) ratesDialog = null
        }
        ratesDialog = dialog
        dialog.show()
    }

    private fun formatSpeciesPercent(tierRate: Float, poolSize: Int): String {
        val perSpeciesPct = (tierRate / poolSize.coerceAtLeast(1)) * 100f
        return String.format(Locale.US, "%.2f%%", perSpeciesPct)
    }

    private fun formatPercent(rate: Float): String {
        val pct = rate * 100f
        return if (pct in 0.001f..0.0999f) {
            String.format(Locale.US, "%.2f%%", pct)
        } else {
            String.format(Locale.US, "%.1f%%", pct)
        }
    }

    private fun startRitualPulseAnimation() {
        ritualPulseAnimator?.cancel()

        val previewScaleX = ObjectAnimator.ofFloat(binding.ivAltarPreview, View.SCALE_X, 1.0f, 1.18f).apply {
            duration = 320L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        val previewScaleY = ObjectAnimator.ofFloat(binding.ivAltarPreview, View.SCALE_Y, 1.0f, 1.18f).apply {
            duration = 320L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        val previewWobble = ObjectAnimator.ofFloat(binding.ivAltarPreview, View.ROTATION, -6f, 6f).apply {
            duration = 240L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }

        val auraScaleX = ObjectAnimator.ofFloat(binding.viewAltarAura, View.SCALE_X, 1.0f, 1.18f).apply {
            duration = 320L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        val auraScaleY = ObjectAnimator.ofFloat(binding.viewAltarAura, View.SCALE_Y, 1.0f, 1.18f).apply {
            duration = 320L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }

        ritualPulseAnimator = AnimatorSet().apply {
            playTogether(previewScaleX, previewScaleY, previewWobble, auraScaleX, auraScaleY)
            start()
        }
    }

    private fun stopRitualPulseAnimation() {
        ritualPulseAnimator?.cancel()
        ritualPulseAnimator = null
        binding.ivAltarPreview.scaleX = 1.0f
        binding.ivAltarPreview.scaleY = 1.0f
        binding.ivAltarPreview.rotation = 0f
        binding.viewAltarAura.scaleX = 1.0f
        binding.viewAltarAura.scaleY = 1.0f
        binding.viewAltarAura.alpha = 1.0f

        if (appContainer.engineSettingsManager.reducedMotionEnabled.value) {
            return
        }

        val idleScaleX = ObjectAnimator.ofFloat(binding.viewAltarAura, View.SCALE_X, 0.96f, 1.05f).apply {
            duration = 1600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        val idleScaleY = ObjectAnimator.ofFloat(binding.viewAltarAura, View.SCALE_Y, 0.96f, 1.05f).apply {
            duration = 1600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        val idleAlpha = ObjectAnimator.ofFloat(binding.viewAltarAura, View.ALPHA, 0.82f, 1.0f).apply {
            duration = 1600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        ritualPulseAnimator = AnimatorSet().apply {
            playTogether(idleScaleX, idleScaleY, idleAlpha)
            start()
        }
    }

    private fun showSummonRevealDialog(result: GachaPullResponse) {
        val pet = result.pet
        val isModern = requireContext().isModernTheme()
        appContainer.soundPlayer.play(Sfx.GACHA_SUMMON)
        val revealRoot = layoutInflater.inflate(
            if (isModern) R.layout.dialog_summon_reveal_modern else R.layout.dialog_summon_reveal,
            null,
            false,
        )
        val dialogBinding = DialogSummonRevealBinding.bind(revealRoot)
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            .setCancelable(true)
            .create()
        dialog.setCanceledOnTouchOutside(true)
        if (isModern) {
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setDimAmount(0.68f)
            }
            dialogBinding.btnRevealConfirm.attachSpringPress(appContainer.engineSettingsManager)
        } else {
            dialogBinding.revealDialogRoot.setBackgroundResource(getRarityBorderDrawable(pet.rarity))
        }

        dialogBinding.tvRevealTitle.text = if (isModern) "Spirit Awakened" else "SPIRIT AWAKENED! ✨"
        dialogBinding.tvRevealName.text = pet.name

        if (result.isNewCompanion) {
            dialogBinding.tvRevealStatusPill.text = if (isModern) "NEW COMPANION" else "✨ NEW COMPANION!"
            dialogBinding.tvRevealStatusPill.setTextColor(
                ContextCompat.getColor(requireContext(), if (isModern) R.color.modern_jade else R.color.hq_jade)
            )
        } else {
            val dupCoins = result.duplicateCoinsAwarded
            val dupDiamonds = result.duplicateDiamondsAwarded
            val bonusLabel = when {
                dupDiamonds > 0 -> if (isModern) "+$dupDiamonds Gems" else "+$dupDiamonds 💎"
                dupCoins > 0 -> if (isModern) "+$dupCoins Coins" else "+$dupCoins 🪙"
                else -> when (pet.rarity.lowercase()) {
                    "secret" -> if (isModern) "+1,500 Gems" else "+1,500 💎"
                    "legendary" -> if (isModern) "+400 Gems" else "+400 💎"
                    "epic" -> if (isModern) "+200 Coins" else "+200 🪙"
                    "rare" -> if (isModern) "+90 Coins" else "+90 🪙"
                    else -> if (isModern) "+30 Coins" else "+30 🪙"
                }
            }
            dialogBinding.tvRevealStatusPill.text = if (isModern) {
                "DUPLICATE · +15 Bond, $bonusLabel"
            } else {
                "🔄 DUPLICATE (+15 ❤️, $bonusLabel)"
            }
            dialogBinding.tvRevealStatusPill.setTextColor(
                ContextCompat.getColor(requireContext(), if (isModern) R.color.modern_accent_ivory else R.color.hq_gold)
            )
        }

        dialogBinding.tvRevealRarity.text = formatRarityLabel(pet.rarity)
        dialogBinding.tvRevealRarity.setTextColor(getRarityColor(pet.rarity))
        val buffSpec = PetBuffCatalog.resolveSpec(pet)
        dialogBinding.tvRevealBuff.text = "${buffSpec.title} — ${buffSpec.summary}"
        dialogBinding.tvRevealSubtext.text = result.message.ifBlank {
            if (result.isNewCompanion) {
                "Added to your Companion Sanctuary!"
            } else {
                "+15 Affection & tiered duplicate bonus awarded!"
            }
        }

        val drawableRes = SpriteAnimator.resolvePetDrawable(requireContext(), pet.petType, pet.spriteKey)
        activeRevealAnimator?.stop()
        val revealAnimator = SpriteAnimator.startAnimation(
            imageView = dialogBinding.ivRevealPetSprite,
            drawableRes = drawableRes,
            rows = 3,
            cols = 4,
            targetRow = 0,
            frameCount = 4,
            fps = 6,
        )
        activeRevealAnimator = revealAnimator

        dialog.setOnDismissListener {
            revealAnimator.stop()
            if (activeRevealAnimator === revealAnimator) {
                activeRevealAnimator = null
            }
        }

        dialogBinding.btnRevealConfirm.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
        playDialogEntranceAnimation(dialogBinding.revealDialogRoot)
    }

    private fun showMultiSummonDialog(result: GachaMultiPullResponse) {
        val isModern = requireContext().isModernTheme()
        appContainer.soundPlayer.play(Sfx.GACHA_SUMMON)
        val multiRoot = layoutInflater.inflate(
            if (isModern) R.layout.dialog_multi_summon_reveal_modern else R.layout.dialog_multi_summon_reveal,
            null,
            false,
        )
        val dialogBinding = DialogMultiSummonRevealBinding.bind(multiRoot)
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(dialogBinding.root)
            .setCancelable(true)
            .create()
        dialog.setCanceledOnTouchOutside(true)
        if (isModern) {
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setDimAmount(0.68f)
            }
            dialogBinding.btnMultiConfirm.attachSpringPress(appContainer.engineSettingsManager)
        } else {
            dialogBinding.multiRevealDialogRoot.setBackgroundResource(getRarityBorderDrawable(result.highestRarity))
        }

        dialogBinding.tvMultiTitle.text = if (isModern) "10x Celestial Convergence" else "10x CELESTIAL CONVERGENCE 🎊"

        val secretCount = result.pets.count { it.rarity.equals("secret", ignoreCase = true) }
        val legendaryCount = result.pets.count { it.rarity.equals("legendary", ignoreCase = true) }
        val epicCount = result.pets.count { it.rarity.equals("epic", ignoreCase = true) }
        val rareCount = result.pets.count { it.rarity.equals("rare", ignoreCase = true) }
        val commonCount = result.pets.count { it.rarity.equals("common", ignoreCase = true) }

        val breakdownList = mutableListOf<String>()
        if (secretCount > 0) breakdownList.add(if (isModern) "$secretCount SECRET" else "$secretCount SECRET 🔮")
        if (legendaryCount > 0) breakdownList.add(if (isModern) "$legendaryCount LEGENDARY" else "$legendaryCount LEGENDARY 🟡")
        if (epicCount > 0) breakdownList.add(if (isModern) "$epicCount EPIC" else "$epicCount EPIC 🟣")
        if (rareCount > 0) breakdownList.add(if (isModern) "$rareCount RARE" else "$rareCount RARE 🔵")
        if (commonCount > 0) breakdownList.add(if (isModern) "$commonCount COMMON" else "$commonCount COMMON 🟢")

        val summaryText = breakdownList.joinToString(" · ").ifBlank {
            "Highest: ${result.highestRarity.uppercase()}"
        }
        dialogBinding.tvMultiStatusPill.text = summaryText
        dialogBinding.tvMultiSubtext.text = result.message.ifBlank {
            "10 mythical companions channeled into your Sanctuary!"
        }

        dialogBinding.containerUnitsGrid.removeAllViews()
        val rowCount = (result.pets.size + 1) / 2

        for (r in 0 until rowCount) {
            val rowLayout = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = (4 * resources.displayMetrics.density).toInt()
                }
            }

            for (c in 0..1) {
                val index = r * 2 + c
                if (index < result.pets.size) {
                    val petItem = result.pets[index]
                    val cardRoot = layoutInflater.inflate(
                        if (isModern) R.layout.item_gacha_unit_modern else R.layout.item_gacha_unit_card,
                        rowLayout,
                        false,
                    )
                    val cardBinding = ItemGachaUnitCardBinding.bind(cardRoot)

                    cardBinding.tvUnitName.text = petItem.name
                    cardBinding.tvUnitRarity.text = formatRarityLabel(petItem.rarity)
                    cardBinding.tvUnitRarity.setTextColor(getRarityColor(petItem.rarity))
                    val unitSpec = PetBuffCatalog.resolveSpec(petItem)
                    cardBinding.tvUnitBuff.text = "${unitSpec.title} • ${unitSpec.shortBadge}"
                    cardBinding.cardUnitRoot.setBackgroundResource(getRarityBorderDrawable(petItem.rarity))

                    val drawableRes = SpriteAnimator.resolvePetDrawable(
                        requireContext(),
                        petItem.petType,
                        petItem.spriteKey,
                    )
                    val frames = SpriteAnimator.loadFrames(
                        imageView = cardBinding.ivUnitSprite,
                        drawableRes = drawableRes,
                        rows = 3,
                        cols = 4,
                        targetRow = 0,
                        frameCount = 1,
                    )
                    if (frames.isNotEmpty()) {
                        cardBinding.ivUnitSprite.setImageBitmap(frames[0])
                    } else {
                        cardBinding.ivUnitSprite.setImageResource(drawableRes)
                    }

                    rowLayout.addView(cardBinding.root)
                } else {
                    val emptySpacer = View(requireContext()).apply {
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f,
                        )
                    }
                    rowLayout.addView(emptySpacer)
                }
            }
            dialogBinding.containerUnitsGrid.addView(rowLayout)
        }

        dialogBinding.btnMultiConfirm.setOnClickListener {
            dialog.dismiss()
        }

        dialog.show()
        playDialogEntranceAnimation(dialogBinding.multiRevealDialogRoot)
    }

    private fun playDialogEntranceAnimation(targetView: View) {
        targetView.scaleX = 0.75f
        targetView.scaleY = 0.75f
        targetView.alpha = 0f
        targetView.animate()
            .scaleX(1f)
            .scaleY(1f)
            .alpha(1f)
            .setDuration(420L)
            .setInterpolator(OvershootInterpolator(1.25f))
            .start()
    }

    private fun getRarityBorderDrawable(rarity: String): Int {
        return requireContext().rarityCardRes(rarity)
    }

    private fun formatRarityLabel(rarity: String): String {
        val isModern = requireContext().isModernTheme()
        return when (rarity.lowercase()) {
            "secret" -> if (isModern) "SECRET" else "🔮 SECRET"
            "legendary" -> if (isModern) "LEGENDARY" else "🟡 LEGENDARY"
            "epic" -> if (isModern) "EPIC" else "🟣 EPIC"
            "rare" -> if (isModern) "RARE" else "🔵 RARE"
            else -> if (isModern) "COMMON" else "🟢 COMMON"
        }
    }

    private fun getRarityColor(rarity: String): Int {
        val colorRes = when (rarity.lowercase()) {
            "secret" -> R.color.hq_crimson
            "legendary" -> R.color.hq_gold
            "epic" -> R.color.hq_violet
            "rare" -> R.color.hq_sky
            else -> R.color.hq_jade
        }
        return ContextCompat.getColor(requireContext(), colorRes)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        altarFloatAnimator?.cancel()
        altarFloatAnimator = null
        confirmPullDialog?.dismiss()
        confirmPullDialog = null
        ratesDialog?.dismiss()
        ratesDialog = null
        ritualPulseAnimator?.cancel()
        ritualPulseAnimator = null
        bannerAnimator?.stop()
        bannerAnimator = null
        activePreviewPetType = null
        activeRevealAnimator?.stop()
        activeRevealAnimator = null
        _binding = null
    }
}
