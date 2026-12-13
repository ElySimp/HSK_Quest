package com.faldo.hsk_quest.ui.worldmap

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.faldo.hsk_quest.MainActivity
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.AreaInfo
import com.faldo.hsk_quest.data.model.MonsterType
import com.faldo.hsk_quest.data.model.StageNode
import com.faldo.hsk_quest.databinding.FragmentWorldMapBinding
import com.faldo.hsk_quest.databinding.ItemStageCardBinding
import com.faldo.hsk_quest.ui.battle.BattleFragment
import com.faldo.hsk_quest.ui.theme.ModernDialogHelper
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrColor
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrRes
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.showHqToast
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.launch

/**
 * World Map Screen featuring:
 * - 9 thematic HSK realms with animated realm transitions
 * - Sequential stage unlocking (Normal 1..4 -> Elite 1..4)
 * - Organic Gatekeeper Boss mechanism (direct skip challenge with 1-Hit KO safety warning)
 * - Offline-first Room stage progress persistence scoped per user
 */
class WorldMapFragment : Fragment() {

    private var _binding: FragmentWorldMapBinding? = null
    private val binding get() = _binding!!

    private val viewModel: WorldMapViewModel by viewModels {
        WorldMapViewModel.factory(appContainer.stageRepository, appContainer.playerRepository)
    }

    private var lastRenderedAreaId: Int = -1
    private var lastTabsSignature: String = ""
    private var lastAnimatedStagesAreaId: Int = -1

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_world_map_modern
        } else {
            R.layout.fragment_world_map
        }
        val root = inflater.inflate(layoutRes, container, false)
        _binding = FragmentWorldMapBinding.bind(root)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        (activity as? MainActivity)?.attachScrollListener(binding.scrollWorldMap)
        binding.scrollWorldMap.applyModernFloatingDockPadding()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.areas.collect { renderAreaTabs(it, viewModel.selectedAreaId.value) } }
                launch {
                    viewModel.selectedAreaId.collect { areaId ->
                        appContainer.ambientMoodStore.updateFromRealm(areaId)
                        renderAreaTabs(viewModel.areas.value, areaId)
                    }
                }
                launch { viewModel.currentAreaInfo.collect(::renderAreaBanner) }
                launch { viewModel.currentStages.collect(::renderStagesList) }
            }
        }
    }

    private fun renderAreaTabs(areas: List<AreaInfo>, selectedId: Int) {
        if (areas.isEmpty()) return
        val signature = buildString {
            append(selectedId).append('|')
            areas.forEach { append(it.areaId).append(':').append(it.isUnlocked).append(':').append(it.isFullyCleared).append(',') }
        }
        if (signature == lastTabsSignature && binding.areaTabsContainer.childCount > 0) return
        lastTabsSignature = signature

        val container = binding.areaTabsContainer
        container.removeAllViews()
        val density = resources.displayMetrics.density

        val isModern = requireContext().isModernTheme()
        areas.forEach { area ->
            val isSelected = area.areaId == selectedId
            val tab = MaterialButton(requireContext()).apply {
                val label = when {
                    isModern && area.isFullyCleared -> "★ HSK ${area.areaId}"
                    isModern -> "HSK ${area.areaId}"
                    area.isUnlocked && area.isFullyCleared -> "★ HSK ${area.areaId}"
                    area.isUnlocked -> "HSK ${area.areaId}"
                    else -> "🔒 HSK ${area.areaId}"
                }
                text = label
                isAllCaps = false
                includeFontPadding = false
                textSize = 12f
                insetTop = 0
                insetBottom = 0
                cornerRadius = (density * if (isModern) 18 else 12).toInt()
                val heightPx = (density * 36).toInt()
                minHeight = heightPx
                minimumHeight = heightPx
                val padH = (density * 14).toInt()
                setPadding(padH, 0, padH, 0)

                if (isModern) {
                    if (!area.isUnlocked) {
                        setIconResource(R.drawable.ic_modern_lock)
                        iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                        iconPadding = (density * 5).toInt()
                        iconSize = (density * 13).toInt()
                    }
                    if (isSelected) {
                        val accent = context.resolveAttrColor(R.attr.hqAccentColor)
                        setBackgroundColor(context.resolveAttrColor(R.attr.hqAccentSoft))
                        setTextColor(accent)
                        iconTint = ColorStateList.valueOf(accent)
                        strokeColor = ColorStateList.valueOf(accent)
                        strokeWidth = (density * 1.25f).toInt()
                    } else {
                        val txtColor = context.resolveAttrColor(
                            if (area.isUnlocked) R.attr.hqSecondaryTextColor else R.attr.hqMutedTextColor
                        )
                        setBackgroundColor(ContextCompat.getColor(context, R.color.modern_surface_glass))
                        setTextColor(txtColor)
                        iconTint = ColorStateList.valueOf(txtColor)
                        strokeColor = ColorStateList.valueOf(context.resolveAttrColor(R.attr.hqHairlineColor))
                        strokeWidth = (density * 1.0f).toInt()
                    }
                } else if (isSelected) {
                    setBackgroundColor(ContextCompat.getColor(context, R.color.hq_gold_glow))
                    setTextColor(ContextCompat.getColor(context, R.color.hq_gold))
                    strokeColor = ContextCompat.getColorStateList(context, R.color.hq_gold)
                    strokeWidth = (density * 1.5f).toInt()
                } else {
                    setBackgroundColor(ContextCompat.getColor(context, R.color.hq_surface))
                    setTextColor(
                        ContextCompat.getColor(
                            context,
                            if (area.isUnlocked) R.color.hq_text_secondary else R.color.hq_text_muted
                        )
                    )
                    strokeColor = ContextCompat.getColorStateList(context, R.color.hq_stroke)
                    strokeWidth = (density * 1.0f).toInt()
                }

                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    heightPx,
                ).apply {
                    marginEnd = (density * 8).toInt()
                }

                attachSpringPress(appContainer.engineSettingsManager)
                setOnClickListener {
                    if (area.areaId != viewModel.selectedAreaId.value) {
                        viewModel.selectArea(area.areaId)
                    }
                }
            }
            container.addView(tab)
        }
    }

    private fun renderAreaBanner(info: AreaInfo?) {
        if (info == null) return
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        with(binding) {
            if (isModern) {
                val accent = ctx.resolveAttrColor(R.attr.hqAccentColor)
                root.findViewById<TextView>(R.id.tv_realm_zh)?.text = info.chineseTitle
                tvAreaTitle.text = info.title
                tvAreaTitle.setTextColor(ContextCompat.getColor(ctx, R.color.modern_text_primary))
                tvAreaClearedStars.text = "${info.clearedCount} / ${info.totalCount} Cleared"
                tvAreaClearedStars.setTextColor(accent)
                tvAreaRecLevel.text = "Rec. Lv. ${info.recommendedLevel}"
                if (info.isUnlocked) {
                    tvAreaLockStatus.text = "Realm Open"
                    tvAreaLockStatus.setTextColor(ContextCompat.getColor(ctx, R.color.modern_jade))
                } else {
                    tvAreaLockStatus.text = "Locked"
                    tvAreaLockStatus.setTextColor(ContextCompat.getColor(ctx, R.color.modern_crimson))
                }
            } else {
                tvAreaTitle.text = "HSK ${info.areaId} · ${info.title} (${info.chineseTitle})"
                tvAreaClearedStars.text = "⭐ ${info.clearedCount}/${info.totalCount}"
                tvAreaRecLevel.text = "🛡️ Rec. Lv. ${info.recommendedLevel}"
                if (info.isUnlocked) {
                    tvAreaLockStatus.text = "🔓 Realm Open"
                    tvAreaLockStatus.setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
                } else {
                    tvAreaLockStatus.text = "🔒 Realm Locked"
                    tvAreaLockStatus.setTextColor(ContextCompat.getColor(ctx, R.color.hq_crimson))
                }
            }
            tvAreaDesc.text = info.description
            tvAreaDesc.visibility = if (info.description.isNotBlank()) View.VISIBLE else View.GONE

            if (lastRenderedAreaId != -1 && lastRenderedAreaId != info.areaId && !appContainer.engineSettingsManager.reducedMotionEnabled.value) {
                cardAreaBanner.alpha = 0.4f
                cardAreaBanner.translationY = -8f
                cardAreaBanner.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
            lastRenderedAreaId = info.areaId
        }
    }

    private fun renderStagesList(stages: List<StageNode>) {
        val container = binding.stagesContainer
        container.removeAllViews()

        if (stages.isEmpty()) return

        val areaId = stages.first().areaId
        val shouldAnimate = lastAnimatedStagesAreaId != areaId && !appContainer.engineSettingsManager.reducedMotionEnabled.value
        lastAnimatedStagesAreaId = areaId
        var animIndex = 0

        val isModern = requireContext().isModernTheme()
        // 1. Normal Encounters Section
        addSectionHeader(
            if (isModern) "NORMAL ENCOUNTERS · STAGES 1–4" else "⚔️ Normal Encounters · Stages 1–4"
        )
        stages.filter { it.monsterType == MonsterType.NORMAL }.forEach { node ->
            addStageCard(node, animIndex++, shouldAnimate)
        }

        // 2. Elite Trials Section
        addSectionHeader(
            if (isModern) "ELITE TRIALS · 2× REWARDS" else "💠 Elite Trials · Elites 1–4 (2x Rewards)"
        )
        stages.filter { it.monsterType == MonsterType.ELITE }.forEach { node ->
            addStageCard(node, animIndex++, shouldAnimate)
        }

        // 3. Organic Gatekeeper Boss Section
        addSectionHeader(
            if (isModern) "REALM GATEKEEPER · DIRECT SKIP" else "👑 Realm Gatekeeper Boss · Direct Realm Skip"
        )
        stages.filter { it.monsterType == MonsterType.BOSS }.forEach { node ->
            addStageCard(node, animIndex++, shouldAnimate)
        }
    }

    private fun addSectionHeader(title: String) {
        val isModern = requireContext().isModernTheme()
        val header = TextView(requireContext()).apply {
            text = title
            if (isModern) {
                setTextColor(ContextCompat.getColor(context, R.color.modern_text_muted))
                textSize = 11f
                letterSpacing = 0.09f
            } else {
                setTextColor(context.resolveAttrColor(R.attr.hqAccentColor, ContextCompat.getColor(context, R.color.hq_gold)))
                textSize = 12f
            }
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            val padV = (resources.displayMetrics.density * 10).toInt()
            setPadding(4, padV, 4, (padV * 0.5f).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        binding.stagesContainer.addView(header)
    }

    private fun addStageCard(node: StageNode, staggerIndex: Int, shouldAnimate: Boolean) {
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val stageView = layoutInflater.inflate(
            if (isModern) R.layout.item_stage_modern else R.layout.item_stage_card,
            binding.stagesContainer,
            false,
        )
        val cardBinding = ItemStageCardBinding.bind(stageView)

        with(cardBinding) {
            when {
                node.isGatekeeper -> {
                    stageCardRoot.setBackgroundResource(ctx.resolveAttrRes(R.attr.hqCardFeaturedBg, R.drawable.bg_card_gold_border))
                    tvStageNumber.text = if (isModern) "BOSS" else "👑 BOSS"
                    tvStageNumber.setTextColor(ctx.resolveAttrColor(R.attr.hqAccentColor, ContextCompat.getColor(ctx, R.color.hq_gold)))
                }
                node.monsterType == MonsterType.ELITE -> {
                    stageCardRoot.setBackgroundResource(
                        if (isModern) R.drawable.bg_modern_card_raised else R.drawable.bg_card_sky_border
                    )
                    tvStageNumber.text = "ELITE ${node.index}"
                    tvStageNumber.setTextColor(ContextCompat.getColor(ctx, R.color.hq_sky))
                }
                else -> {
                    stageCardRoot.setBackgroundResource(ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card))
                    tvStageNumber.text = "${node.areaId}-${node.index}"
                    tvStageNumber.setTextColor(ctx.resolveAttrColor(R.attr.hqPrimaryTextColor, ContextCompat.getColor(ctx, R.color.hq_text_primary)))
                }
            }

            if (isModern) {
                btnStageAction.cornerRadius = (resources.displayMetrics.density * 19).toInt()
                btnStageAction.iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                btnStageAction.iconPadding = (resources.displayMetrics.density * 5).toInt()
                btnStageAction.iconSize = (resources.displayMetrics.density * 14).toInt()
            }
            stageCardRoot.attachSpringPress(appContainer.engineSettingsManager)
            btnStageAction.attachSpringPress(appContainer.engineSettingsManager)

            tvStageTitle.text = node.title
            tvStageSubtitle.text = node.subtitle
            tvMonsterStats.text = if (isModern) {
                "${node.maxHp} HP · ${node.def} DEF · ${node.dmg} DMG"
            } else {
                "❤️ ${node.maxHp} HP · 🛡️ ${node.def} DEF · ⚔️ ${node.dmg} Dmg"
            }
            tvRewardsPreview.text = if (isModern) {
                "+${node.xpReward} XP · +${node.coinReward} Coins"
            } else {
                "+${node.xpReward} XP · +${node.coinReward} 🪙"
            }

            if (node.isCleared) {
                tvStageStars.visibility = View.VISIBLE
                tvStageStars.text = if (isModern) "★".repeat(node.stars.coerceAtLeast(1)) else "⭐".repeat(node.stars.coerceAtLeast(1))
                btnStageAction.isEnabled = true
                btnStageAction.alpha = 1.0f
                btnStageAction.text = "Rematch"
                btnStageAction.icon = null
                btnStageAction.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(
                        ctx,
                        if (isModern) R.color.modern_surface_raised else R.color.hq_surface_light,
                    )
                )
                val rematchColor = ctx.resolveAttrColor(R.attr.hqAccentColor, ContextCompat.getColor(ctx, R.color.hq_gold))
                btnStageAction.setTextColor(rematchColor)
                btnStageAction.setOnClickListener { launchBattle(node) }
                stageCardRoot.setOnClickListener { launchBattle(node) }
            } else if (node.isLocked) {
                tvStageStars.visibility = View.GONE
                btnStageAction.isEnabled = false
                btnStageAction.alpha = 0.55f
                btnStageAction.text = if (isModern) "Locked" else "🔒 Locked"
                if (isModern) btnStageAction.setIconResource(R.drawable.ic_modern_lock)
                btnStageAction.backgroundTintList = ColorStateList.valueOf(
                    ContextCompat.getColor(ctx, R.color.hq_surface_high)
                )
                val mutedTxt = ContextCompat.getColor(ctx, R.color.hq_text_muted)
                btnStageAction.setTextColor(mutedTxt)
                if (isModern) btnStageAction.iconTint = ColorStateList.valueOf(mutedTxt)
                val areaOpen = viewModel.currentAreaInfo.value?.isUnlocked ?: (node.areaId == 1)
                val lockReason = if (!areaOpen && node.areaId > 1) {
                    "Defeat the HSK ${node.areaId - 1} Gatekeeper Boss first to unlock HSK ${node.areaId}."
                } else {
                    "Clear the previous stage in HSK ${node.areaId} to unlock this encounter."
                }
                stageCardRoot.setOnClickListener { showHqToast(lockReason) }
            } else {
                tvStageStars.visibility = View.GONE
                btnStageAction.isEnabled = true
                btnStageAction.alpha = 1.0f
                if (isModern) {
                    btnStageAction.text = if (node.isGatekeeper) "Boss" else "Battle"
                    btnStageAction.setIconResource(if (node.isGatekeeper) R.drawable.ic_modern_crown else R.drawable.ic_modern_sword)
                    btnStageAction.iconTint = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.modern_accent_on))
                } else {
                    btnStageAction.text = if (node.isGatekeeper) "👑 Boss" else "⚔️ Battle"
                }
                btnStageAction.backgroundTintList = ColorStateList.valueOf(
                    if (isModern) ctx.resolveAttrColor(R.attr.hqAccentColor) else ContextCompat.getColor(ctx, R.color.hq_gold)
                )
                btnStageAction.setTextColor(ContextCompat.getColor(ctx, R.color.hq_bg_deep))
                val clickAction = {
                    if (viewModel.shouldWarnGatekeeperBoss(node)) {
                        showGatekeeperWarningDialog(node)
                    } else {
                        launchBattle(node)
                    }
                }
                btnStageAction.setOnClickListener { clickAction() }
                stageCardRoot.setOnClickListener { clickAction() }
            }

            if (shouldAnimate) {
                root.alpha = 0f
                root.translationY = 18f
                root.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay((staggerIndex * 24L).coerceAtMost(180L))
                    .setDuration(220L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
        }

        binding.stagesContainer.addView(cardBinding.root)
    }

    private fun showGatekeeperWarningDialog(node: StageNode) {
        val playerLvl = viewModel.playerLevel.value
        val recLvl = viewModel.currentAreaInfo.value?.recommendedLevel ?: (node.areaId * 2)
        val isModern = requireContext().isModernTheme()

        ModernDialogHelper.createConfirmDialog(
            context = requireContext(),
            title = if (isModern) "Gatekeeper Boss Trial" else "⚠️ Gatekeeper Boss Trial",
            message = "You are challenging the HSK ${node.areaId} Gatekeeper Boss at Lv. $playerLvl " +
                "(Recommended: Lv. $recLvl).\n\n" +
                "Gatekeepers allow skilled scholars to unlock the next HSK realm immediately, " +
                "but wrong answers trigger a 1-Hit KO Crushing Blow unless absorbed by a Pet Shield!\n\n" +
                "Do you dare proceed?",
            positiveText = if (isModern) "Challenge Boss" else "⚔️ Challenge Boss",
            negativeText = "Train More",
            iconRes = R.drawable.ic_modern_crown,
            iconTintRes = R.color.modern_crimson,
            isDestructive = true,
            onPositive = { launchBattle(node) },
        ).show()
    }

    private fun launchBattle(node: StageNode) {
        val args = Bundle().apply {
            putInt(BattleFragment.ARG_AREA_ID, node.areaId)
            putString(BattleFragment.ARG_MONSTER_TYPE, node.monsterType.apiName)
            putInt(BattleFragment.ARG_MONSTER_INDEX, node.index)
        }
        findNavController().navigate(R.id.action_worldmap_to_battle, args)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        lastTabsSignature = ""
        lastRenderedAreaId = -1
        lastAnimatedStagesAreaId = -1
        _binding = null
    }
}
