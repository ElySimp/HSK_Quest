package com.faldo.hsk_quest.ui.character

import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavOptions
import androidx.navigation.fragment.findNavController
import com.faldo.hsk_quest.MainActivity
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.PetItem
import com.faldo.hsk_quest.data.model.Player
import com.faldo.hsk_quest.data.remote.SessionEventBus
import com.faldo.hsk_quest.databinding.FragmentCharacterBinding
import com.faldo.hsk_quest.engine.DamageCalculator
import com.faldo.hsk_quest.engine.PetBuffCatalog
import com.faldo.hsk_quest.engine.ResolvedQuestionEngine
import com.faldo.hsk_quest.ui.theme.ModernDialogHelper
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernSheetChrome
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.util.AvatarLoader
import com.faldo.hsk_quest.util.Constants
import com.faldo.hsk_quest.util.UiLocaleMapper
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.readableError
import com.faldo.hsk_quest.util.showHqToast
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CharacterFragment : Fragment() {

    private var _binding: FragmentCharacterBinding? = null
    private val binding get() = _binding!!

    private val viewModel: CharacterViewModel by viewModels {
        CharacterViewModel.factory(
            playerRepository = appContainer.playerRepository,
            authRepository = appContainer.authRepository,
            petRepository = appContainer.petRepository,
            battleSyncManager = appContainer.battleSyncManager,
            tokenManager = appContainer.tokenManager,
        )
    }

    private var editProfileSheet: BottomSheetDialog? = null

    private val pickAvatarLauncher =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri == null) return@registerForActivityResult
            val ctx = context ?: return@registerForActivityResult
            val userId = (viewModel.state.value as? CharacterViewModel.UiState.Loaded)?.player?.userId
            val localFile = userId?.let { AvatarLoader.localAvatarCacheFile(ctx, it) }
            viewLifecycleOwner.lifecycleScope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    AvatarCropDialog.decodeOrientedBitmap(ctx, uri)
                }
                if (decoded == null) {
                    showHqToast(getString(R.string.char_image_err))
                    return@launch
                }
                AvatarCropDialog.show(ctx, decoded) { bytes, mimeType ->
                    viewModel.uploadAvatar(bytes, mimeType, localFile)
                }
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_character_modern
        } else {
            R.layout.fragment_character
        }
        val root = inflater.inflate(layoutRes, container, false)
        _binding = FragmentCharacterBinding.bind(root)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        (activity as? MainActivity)?.attachScrollListener(binding.characterRoot)
        binding.characterRoot.applyModernFloatingDockPadding()

        val settings = appContainer.engineSettingsManager
        val isModern = requireContext().isModernTheme()
        val circleRadiusPx = (resources.displayMetrics.density * 18).toInt()
        listOf(
            binding.btnAddStr,
            binding.btnAddDex,
            binding.btnAddDef,
            binding.btnAddVit,
            binding.btnSubStr,
            binding.btnSubDex,
            binding.btnSubDef,
            binding.btnSubVit,
        ).forEach { btn ->
            if (isModern) {
                btn.cornerRadius = circleRadiusPx
            }
            btn.attachSpringPress(settings)
        }
        listOf(
            binding.btnEditProfile,
            binding.cardOpenSettings,
            binding.btnCharacterRetry,
            binding.btnLogout,
            binding.btnResetStagedStats,
            binding.btnConfirmStagedStats,
        ).forEach { it.attachSpringPress(settings) }

        val launchAvatarPicker: () -> Unit = {
            pickAvatarLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }
        view.findViewById<View>(R.id.frame_profile_avatar)?.apply {
            attachSpringPress(settings)
            setOnClickListener { launchAvatarPicker() }
        }
        view.findViewById<View>(R.id.btn_change_avatar)?.apply {
            attachSpringPress(settings)
            setOnClickListener { launchAvatarPicker() }
        }

        val statButtonPairs = listOf(
            "str" to (binding.btnAddStr to binding.btnSubStr),
            "dex" to (binding.btnAddDex to binding.btnSubDex),
            "def" to (binding.btnAddDef to binding.btnSubDef),
            "vit" to (binding.btnAddVit to binding.btnSubVit),
        )
        statButtonPairs.forEach { (statName, buttons) ->
            val (addBtn, subBtn) = buttons
            addBtn.setOnClickListener { viewModel.incrementStagedStat(statName, 1) }
            addBtn.setOnLongClickListener {
                viewModel.incrementStagedStat(statName, 5)
                true
            }
            subBtn.setOnClickListener { viewModel.decrementStagedStat(statName) }
        }
        binding.btnResetStagedStats.setOnClickListener { viewModel.resetStagedStats() }
        binding.btnConfirmStagedStats.setOnClickListener { viewModel.confirmStagedAllocation() }

        binding.btnEditProfile.isEnabled = false
        binding.btnEditProfile.setOnClickListener {
            val player = (viewModel.state.value as? CharacterViewModel.UiState.Loaded)?.player
            if (player != null) {
                if (isModern) {
                    showEditProfileBottomSheet(player, launchAvatarPicker)
                } else {
                    showEditProfileDialog(player)
                }
            } else {
                showHqToast(getString(R.string.char_profile_loading))
            }
        }
        binding.btnCharacterRetry.setOnClickListener { viewModel.loadProfile() }

        binding.cardOpenSettings.setOnClickListener {
            findNavController().navigate(R.id.action_character_to_settings)
        }
        view.findViewById<MaterialButton>(R.id.btn_cloud_sync_now)?.apply {
            attachSpringPress(settings)
            setOnClickListener { viewModel.syncCloudNow() }
        }

        binding.btnLogout.setOnClickListener {
            ModernDialogHelper.createConfirmDialog(
                context = requireContext(),
                title = getString(if (isModern) R.string.dialog_signout_title else R.string.dialog_logout_title),
                message = getString(if (isModern) R.string.dialog_signout_msg else R.string.dialog_logout_msg),
                positiveText = getString(if (isModern) R.string.common_sign_out else R.string.common_log_out),
                negativeText = getString(R.string.common_cancel),
                iconRes = R.drawable.ic_modern_retreat_crest,
                isDestructive = true,
                onPositive = {
                    viewLifecycleOwner.lifecycleScope.launch {
                        appContainer.authRepository.logout()
                        appContainer.playerRepository.clearMemoryCache()
                        appContainer.questRepository.clearMemoryCache()
                        appContainer.petRepository.clearMemoryCache()
                        appContainer.shopRepository.clearMemoryCache()
                        appContainer.gachaRepository.clearMemoryCache()
                        appContainer.leaderboardRepository.clearMemoryCache()
                        SessionEventBus.resetExpiryFlag()
                        val navOptions = NavOptions.Builder()
                            .setPopUpTo(R.id.nav_graph, true)
                            .build()
                        findNavController().navigate(R.id.loginFragment, null, navOptions)
                    }
                },
            ).show()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect(::renderState) }
                launch {
                    combine(
                        viewModel.activePet,
                        viewModel.stagedStats,
                        viewModel.isAllocating,
                    ) { pet, staged, allocating ->
                        Triple(pet, staged, allocating)
                    }.collect { (pet, staged, allocating) ->
                        val loaded = (viewModel.state.value as? CharacterViewModel.UiState.Loaded)?.player
                        if (loaded != null) {
                            bindPlayer(loaded, pet, staged, allocating)
                        }
                    }
                }
                launch {
                    combine(viewModel.pendingSyncCount, viewModel.isSyncingCloud) { pending, syncing ->
                        pending to syncing
                    }.collect { (pending, syncing) ->
                        val tvStatus = _binding?.root?.findViewById<TextView>(R.id.tv_cloud_sync_status)
                        val btnSync = _binding?.root?.findViewById<MaterialButton>(R.id.btn_cloud_sync_now)
                        tvStatus?.text = when {
                            syncing -> getString(R.string.common_syncing_cloud)
                            pending > 0 -> getString(R.string.common_pending_sync_fmt, pending)
                            else -> getString(R.string.char_all_synced)
                        }
                        btnSync?.isEnabled = !syncing
                        btnSync?.text = getString(if (syncing) R.string.common_syncing else R.string.common_sync_now)
                    }
                }
                launch {
                    viewModel.isUploadingAvatar.collect { uploading ->
                        _binding?.root?.findViewById<ProgressBar>(R.id.progress_avatar_upload)
                            ?.visibility = if (uploading) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    viewModel.isAllocating.collect { isAllocating ->
                        val loadedPlayer = (viewModel.state.value as? CharacterViewModel.UiState.Loaded)?.player
                        if (loadedPlayer != null) {
                            bindPlayer(loadedPlayer, viewModel.activePet.value, viewModel.stagedStats.value, isAllocating)
                        }
                    }
                }
                launch {
                    viewModel.toastMessage.collect { msg ->
                        if (msg != null) {
                            showHqToast(readableError(msg))
                            viewModel.clearToastMessage()
                        }
                    }
                }
                launch {
                    val settingsManager = appContainer.engineSettingsManager
                    combine(settingsManager.devModeUnlocked, settingsManager.selectedMode) { unlocked, mode ->
                        unlocked to mode
                    }.collect { (unlocked, mode) ->
                        binding.tvActiveQuestionEngine.text = if (unlocked) {
                            val resolved = ResolvedQuestionEngine.resolve(
                                configuredMode = mode,
                                isMlModelReady = settingsManager.isMlCatModelAvailable,
                            )
                            resolved.formatCompactBadge()
                        } else {
                            getString(R.string.char_settings_sub)
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadProfile()
    }

    private fun renderState(state: CharacterViewModel.UiState) {
        when (state) {
            CharacterViewModel.UiState.Loading -> {
                binding.progressCharacter.visibility = View.VISIBLE
                binding.cardCharacterError.visibility = View.GONE
            }
            is CharacterViewModel.UiState.Loaded -> {
                binding.progressCharacter.visibility = View.GONE
                binding.cardCharacterError.visibility = View.GONE
                binding.btnEditProfile.isEnabled = true
                bindPlayer(state.player, viewModel.activePet.value, viewModel.stagedStats.value, viewModel.isAllocating.value)
            }
            is CharacterViewModel.UiState.Error -> {
                binding.progressCharacter.visibility = View.GONE
                binding.cardCharacterError.visibility = View.VISIBLE
                binding.tvCharacterError.text = readableError(state.message)
                showHqToast(readableError(state.message))
            }
        }
    }

    private fun bindPlayer(
        player: Player,
        activePet: PetItem? = viewModel.activePet.value,
        staged: CharacterViewModel.StagedStatAllocation = viewModel.stagedStats.value,
        isAllocating: Boolean = viewModel.isAllocating.value,
    ) {
        val s = player.stats
        val isModern = requireContext().isModernTheme()
        with(binding) {
            tvUsername.text = player.username
            tvLevel.text = getString(R.string.home_level_format, s.level)
            tvHskTarget.text = if (isModern) {
                getString(R.string.char_hsk_target_fmt, player.hskTarget)
            } else {
                "🎯 ${getString(R.string.char_hsk_target_fmt, player.hskTarget)}"
            }
            tvLeague.text = UiLocaleMapper.leagueLabel(requireContext(), s.league)

            val previewVit = s.statVit + staged.vit
            val previewMaxHp = if (staged.vit > 0) s.maxHp + (staged.vit * 5) else s.maxHp
            val previewHp = if (staged.vit > 0) (s.hp + (staged.vit * 5)).coerceAtMost(previewMaxHp) else s.hp

            tvDiamonds.text = if (isModern) "${s.diamonds}" else "💎 ${s.diamonds}"
            tvCoins.text = if (isModern) "${s.coins}" else "🪙 ${s.coins}"
            tvSurvivalHp.text = if (isModern) "$previewHp/$previewMaxHp" else "❤️ $previewHp/$previewMaxHp"

            if (isModern) {
                val ivAvatar = root.findViewById<ImageView>(R.id.iv_profile_avatar)
                val tvMonogram = root.findViewById<TextView>(R.id.tv_profile_monogram)
                tvMonogram?.text = player.username.firstOrNull()?.uppercaseChar()?.toString() ?: "侠"
                if (ivAvatar != null) {
                    AvatarLoader.loadAvatar(
                        imageView = ivAvatar,
                        fallbackView = tvMonogram,
                        avatarUrl = player.avatarUrl,
                        userId = player.userId,
                        fallbackPetType = activePet?.petType,
                        fallbackPetSpriteKey = activePet?.spriteKey,
                    )
                }
                val xpPct = ((s.xp * 100) / s.xpToNextLevel.coerceAtLeast(1)).coerceIn(0, 100)
                root.findViewById<LinearProgressIndicator>(R.id.progress_profile_xp)
                    ?.setProgressCompat(xpPct, true)
                root.findViewById<TextView>(R.id.tv_profile_xp_meta)?.text =
                    getString(R.string.char_xp_meta_fmt, s.xp, s.xpToNextLevel)

                val spec = PetBuffCatalog.resolveActiveSpec(activePet)
                val previewStr = s.statStr + staged.str
                val previewDex = s.statDex + staged.dex
                val previewDef = s.statDef + staged.def
                val baseAtk = DamageCalculator.baseDamage(previewStr)
                val petAtkBonus = if (spec != null && spec.damageBonusPct > 0) {
                    DamageCalculator.roundTenth(baseAtk * (spec.damageBonusPct / 100.0))
                } else {
                    0.0
                }
                val atkText = if (petAtkBonus > 0.0) {
                    "$baseAtk (+${DamageCalculator.formatDecimal(petAtkBonus)})"
                } else {
                    baseAtk.toString()
                }
                val baseCrit = DamageCalculator.critMultiplier(previewDex)
                val petCritBonus = if (spec != null && spec.critDamageBonusPct > 0) {
                    spec.critDamageBonusPct / 100.0
                } else {
                    0.0
                }
                val critText = if (petCritBonus > 0.0) {
                    String.format(java.util.Locale.US, "%.2fx (+%.2fx)", baseCrit, petCritBonus)
                } else {
                    String.format(java.util.Locale.US, "%.2fx", baseCrit)
                }
                val defPct = DamageCalculator.defReductionRatio(previewDef) * 100.0
                val defText = if (spec != null && spec.monsterDamageReductionPct > 0) {
                    String.format(java.util.Locale.US, "%.1f%% (+%d%% Pet)", defPct, spec.monsterDamageReductionPct)
                } else {
                    String.format(java.util.Locale.US, "%.1f%%", defPct)
                }
                root.findViewById<TextView>(R.id.tv_effective_atk)?.text = atkText
                root.findViewById<TextView>(R.id.tv_effective_crit)?.text = critText
                root.findViewById<TextView>(R.id.tv_effective_def)?.text = defText
                root.findViewById<TextView>(R.id.tv_effective_hp)?.text = "$previewHp / $previewMaxHp"
                root.findViewById<TextView>(R.id.tv_effective_pet_source)?.text = when {
                    staged.total > 0 -> getString(R.string.char_live_preview_fmt, staged.total)
                    activePet == null -> getString(R.string.char_no_pet_buff)
                    activePet.isSleeping -> {
                        val name = UiLocaleMapper.petSpeciesName(
                            requireContext(),
                            activePet.petType,
                            activePet.name.substringBefore(" (").ifBlank { activePet.name },
                        )
                        getString(R.string.char_pet_resting_fmt, name, activePet.affection.toInt())
                    }
                    else -> {
                        val name = UiLocaleMapper.petSpeciesName(
                            requireContext(),
                            activePet.petType,
                            activePet.name.substringBefore(" (").ifBlank { activePet.name },
                        )
                        "$name · ${UiLocaleMapper.petBuffShortBadge(requireContext(), activePet.petType, activePet.buffType)}"
                    }
                }
            }

            val pointsAvailable = s.unspentStatPoints
            val remaining = (pointsAvailable - staged.total).coerceAtLeast(0)
            tvUnspentPoints.text = if (staged.total > 0) {
                getString(R.string.char_points_left_fmt, remaining, staged.total)
            } else {
                getString(R.string.stat_points_available, pointsAvailable)
            }
            bannerUnspentPoints.visibility = if (pointsAvailable > 0) View.VISIBLE else View.GONE

            tvStrValue.text = (s.statStr + staged.str).toString()
            tvDexValue.text = (s.statDex + staged.dex).toString()
            tvDefValue.text = (s.statDef + staged.def).toString()
            tvVitValue.text = (s.statVit + staged.vit).toString()

            val canAddMore = !isAllocating && remaining > 0
            val addAlpha = if (canAddMore) 1.0f else 0.35f
            listOf(btnAddStr, btnAddDex, btnAddDef, btnAddVit).forEach {
                it.isEnabled = canAddMore
                it.alpha = addAlpha
            }

            fun bindStagedRow(badge: TextView, subBtn: MaterialButton, count: Int) {
                badge.visibility = if (count > 0) View.VISIBLE else View.GONE
                badge.text = "+$count"
                val canSub = !isAllocating && count > 0
                subBtn.isEnabled = canSub
                subBtn.alpha = if (canSub) 1.0f else 0.3f
            }
            bindStagedRow(tvStagedStr, btnSubStr, staged.str)
            bindStagedRow(tvStagedDex, btnSubDex, staged.dex)
            bindStagedRow(tvStagedDef, btnSubDef, staged.def)
            bindStagedRow(tvStagedVit, btnSubVit, staged.vit)

            layoutStatConfirmBar.visibility = if (staged.total > 0) View.VISIBLE else View.GONE
            if (staged.total > 0) {
                tvStatConfirmSummary.text = "Staged: +${staged.total} pts · $remaining left"
                btnResetStagedStats.isEnabled = !isAllocating
                btnConfirmStagedStats.isEnabled = !isAllocating
                btnConfirmStagedStats.text = if (isAllocating) "Applying..." else "Apply (+${staged.total})"
            }
        }
    }

    private fun showEditProfileBottomSheet(player: Player, onPickPhoto: () -> Unit) {
        editProfileSheet?.dismiss()
        val ctx = requireContext()
        val sheet = BottomSheetDialog(ctx)
        sheet.applyModernSheetChrome()
        val sheetRoot = layoutInflater.inflate(R.layout.sheet_edit_profile_modern, null, false)
        sheet.setContentView(sheetRoot)

        val settings = appContainer.engineSettingsManager
        val ivPreview = sheetRoot.findViewById<ImageView>(R.id.iv_sheet_avatar_preview)
        val tvMonogram = sheetRoot.findViewById<TextView>(R.id.tv_sheet_avatar_monogram)
        val btnPickPhoto = sheetRoot.findViewById<MaterialButton>(R.id.btn_sheet_pick_photo)
        val btnRemovePhoto = sheetRoot.findViewById<MaterialButton>(R.id.btn_sheet_remove_photo)
        val tilUsername = sheetRoot.findViewById<TextInputLayout>(R.id.til_sheet_username)
        val etUsername = sheetRoot.findViewById<TextInputEditText>(R.id.et_sheet_username)
        val chipGroup = sheetRoot.findViewById<ChipGroup>(R.id.chip_group_sheet_hsk)
        val btnCancel = sheetRoot.findViewById<MaterialButton>(R.id.btn_sheet_cancel_profile)
        val btnSave = sheetRoot.findViewById<MaterialButton>(R.id.btn_sheet_save_profile)

        listOf(btnPickPhoto, btnRemovePhoto, btnCancel, btnSave).forEach {
            it.attachSpringPress(settings)
        }

        val activePet = viewModel.activePet.value
        tvMonogram.text = player.username.firstOrNull()?.uppercaseChar()?.toString() ?: "侠"
        AvatarLoader.loadAvatar(
            imageView = ivPreview,
            fallbackView = tvMonogram,
            avatarUrl = player.avatarUrl,
            userId = player.userId,
            fallbackPetType = activePet?.petType,
            fallbackPetSpriteKey = activePet?.spriteKey,
        )
        val hasLocalAvatar = AvatarLoader.localAvatarCacheFile(ctx, player.userId).let { it.exists() && it.length() > 0 }
        btnRemovePhoto.isEnabled = !player.avatarUrl.isNullOrBlank() || hasLocalAvatar
        btnRemovePhoto.alpha = if (btnRemovePhoto.isEnabled) 1f else 0.45f

        etUsername.setText(player.username)

        for (level in Constants.HSK_MIN_LEVEL..Constants.HSK_MAX_LEVEL) {
            val chip = Chip(ctx).apply {
                id = View.generateViewId()
                tag = level
                text = getString(R.string.hsk_level_format, level)
                isCheckable = true
                isChecked = level == player.hskTarget
                chipBackgroundColor = ContextCompat.getColorStateList(ctx, R.color.btn_chip_bg)
                chipStrokeColor = ContextCompat.getColorStateList(ctx, R.color.btn_chip_stroke)
                chipStrokeWidth = resources.displayMetrics.density
                setTextColor(ContextCompat.getColorStateList(ctx, R.color.btn_chip_text))
            }
            chipGroup.addView(chip)
        }

        btnPickPhoto.setOnClickListener {
            sheet.dismiss()
            onPickPhoto()
        }
        btnRemovePhoto.setOnClickListener {
            val localFile = AvatarLoader.localAvatarCacheFile(ctx, player.userId)
            viewModel.removeAvatar(localFile)
            sheet.dismiss()
        }
        btnCancel.setOnClickListener { sheet.dismiss() }
        btnSave.setOnClickListener {
            val newUsername = etUsername.text?.toString()?.trim().orEmpty()
            if (!Constants.USERNAME_REGEX.matches(newUsername)) {
                tilUsername.error = getString(R.string.auth_err_username)
                return@setOnClickListener
            }
            tilUsername.error = null
            val checkedChip = chipGroup.findViewById<Chip>(chipGroup.checkedChipId)
            val selectedHsk = (checkedChip?.tag as? Int) ?: player.hskTarget
            viewModel.updateProfile(newUsername, selectedHsk)
            sheet.dismiss()
        }

        sheet.setOnDismissListener {
            if (editProfileSheet === sheet) {
                editProfileSheet = null
            }
        }
        editProfileSheet = sheet
        sheet.show()
    }

    private fun showEditProfileDialog(player: Player) {
        val ctx = requireContext()
        val dp = { value: Int -> (value * resources.displayMetrics.density).toInt() }

        val scrollWrapper = ScrollView(ctx)
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), dp(8))
        }
        scrollWrapper.addView(container)

        val tilUsername = TextInputLayout(ctx).apply {
            hint = getString(R.string.auth_username)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
        }

        val etUsername = TextInputEditText(tilUsername.context).apply {
            setText(player.username)
            inputType = InputType.TYPE_CLASS_TEXT
            maxLines = 1
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
        }
        tilUsername.addView(etUsername)
        container.addView(tilUsername)

        val tvTargetLabel = TextView(ctx).apply {
            text = "Target HSK Level (1–9)"
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_secondary))
            textSize = 14f
            setPadding(0, dp(16), 0, dp(8))
        }
        container.addView(tvTargetLabel)

        val chipGroup = ChipGroup(ctx).apply {
            isSingleSelection = true
            isSelectionRequired = true
        }

        for (level in Constants.HSK_MIN_LEVEL..Constants.HSK_MAX_LEVEL) {
            val chip = Chip(ctx).apply {
                id = View.generateViewId()
                tag = level
                text = getString(R.string.hsk_level_format, level)
                isCheckable = true
                isChecked = level == player.hskTarget
                chipBackgroundColor = ContextCompat.getColorStateList(ctx, R.color.btn_chip_bg)
                chipStrokeColor = ContextCompat.getColorStateList(ctx, R.color.btn_chip_stroke)
                chipStrokeWidth = resources.displayMetrics.density
                setTextColor(ContextCompat.getColorStateList(ctx, R.color.btn_chip_text))
            }
            chipGroup.addView(chip)
        }
        container.addView(chipGroup)

        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle("Edit Hero Profile")
            .setView(scrollWrapper)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val newUsername = etUsername.text?.toString()?.trim().orEmpty()
                if (!Constants.USERNAME_REGEX.matches(newUsername)) {
                    tilUsername.error = getString(R.string.auth_err_username)
                    return@setOnClickListener
                }
                tilUsername.error = null
                val checkedChip = chipGroup.findViewById<Chip>(chipGroup.checkedChipId)
                val selectedHsk = (checkedChip?.tag as? Int) ?: player.hskTarget
                viewModel.updateProfile(newUsername, selectedHsk)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        editProfileSheet?.dismiss()
        editProfileSheet = null
        _binding = null
    }
}
