package com.faldo.hsk_quest.ui.settings

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.faldo.hsk_quest.BuildConfig
import com.faldo.hsk_quest.MainActivity
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.local.AppLanguageMode
import com.faldo.hsk_quest.data.local.DevTtsEngineMode
import com.faldo.hsk_quest.data.local.EngineSettingsManager
import com.faldo.hsk_quest.data.local.TtsVoiceGender
import com.faldo.hsk_quest.data.local.UiThemeMode
import com.faldo.hsk_quest.databinding.FragmentSettingsBinding
import com.faldo.hsk_quest.engine.QuestionEngineMode
import com.faldo.hsk_quest.engine.ResolvedQuestionEngine
import com.faldo.hsk_quest.ui.theme.ModernDialogHelper
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrRes
import com.faldo.hsk_quest.util.AppUpdateVersionHelper
import com.faldo.hsk_quest.util.DownloadState
import com.faldo.hsk_quest.util.HapticHelper
import com.faldo.hsk_quest.util.MandarinToneColorizer
import com.faldo.hsk_quest.util.Resource
import com.faldo.hsk_quest.util.Sfx
import com.faldo.hsk_quest.util.TtsHelper
import com.faldo.hsk_quest.util.UpdateCheckState
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.readableError
import com.faldo.hsk_quest.util.showHqToast
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Player settings screen (audio volume sliders, Mandarin TTS speed & preview, battle comfort toggles)
 * with a hidden server-verified Research & Developer Mode section for test accounts.
 */
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private var tts: TextToSpeech? = null
    private var isTtsReady: Boolean = false
    private var footerTapCount = 0
    private var lastFooterTapMs = 0L
    private var activeDownloadJob: kotlinx.coroutines.Job? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_settings_modern
        } else {
            R.layout.fragment_settings
        }
        val view = inflater.inflate(layoutRes, container, false)
        _binding = FragmentSettingsBinding.bind(view)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        (activity as? MainActivity)?.attachScrollListener(binding.settingsRoot)
        binding.settingsRoot.applyModernFloatingDockPadding()
        initPreviewTts()

        val settingsManager = appContainer.engineSettingsManager
        settingsManager.syncAppLanguageFromDelegate()
        binding.tvSettingsVersionFooter.text = if (requireContext().isModernTheme()) {
            getString(R.string.settings_version_footer_modern, BuildConfig.VERSION_NAME)
        } else {
            getString(R.string.settings_version_footer_legacy, BuildConfig.VERSION_NAME)
        }
        binding.btnLangSystem.attachSpringPress(settingsManager)
        binding.btnLangEnglish.attachSpringPress(settingsManager)
        binding.btnLangChinese.attachSpringPress(settingsManager)
        binding.cardThemeLegacy.attachSpringPress(settingsManager)
        binding.cardThemeModern.attachSpringPress(settingsManager)
        binding.btnResetSettings.attachSpringPress(settingsManager)

        bindPlayerPreferences(settingsManager)
        bindDevModeUnlockFooter(settingsManager)
        bindDevToolsControls(settingsManager)
        bindAppUpdatesSection(settingsManager)

        val btnSettingsSync = view.findViewById<MaterialButton>(R.id.btn_settings_cloud_sync_now)
        val tvSettingsSync = view.findViewById<TextView>(R.id.tv_settings_cloud_sync_status)
        btnSettingsSync?.apply {
            attachSpringPress(settingsManager)
            setOnClickListener {
                isEnabled = false
                text = getString(R.string.common_syncing)
                tvSettingsSync?.text = getString(R.string.common_syncing_cloud)
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = appContainer.battleSyncManager.syncAllNow()
                    showHqToast(res.message)
                    text = getString(R.string.common_sync_now)
                    isEnabled = true
                    tvSettingsSync?.text = if (res.remainingPending > 0) {
                        getString(R.string.common_pending_sync_fmt, res.remainingPending)
                    } else {
                        getString(R.string.common_all_synced)
                    }
                }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val username = appContainer.tokenManager.getUsername() ?: "guest"
            settingsManager.refreshDevModeForUser(username)
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    val username = appContainer.tokenManager.getUsername() ?: "guest"
                    appContainer.battleSyncManager.observeTotalPendingCount(username).collect { count ->
                        tvSettingsSync?.text = if (count > 0) {
                            getString(R.string.common_pending_sync_fmt, count)
                        } else {
                            getString(R.string.common_all_synced)
                        }
                    }
                }
                launch {
                    settingsManager.appLanguageMode.collect { mode ->
                        renderAppLanguage(mode)
                    }
                }
                launch {
                    settingsManager.uiThemeMode.collect { mode ->
                        renderThemePicker(mode)
                    }
                }
                launch {
                    settingsManager.toneColorsEnabled.collect { enabled ->
                        if (binding.switchToneColors.isChecked != enabled) {
                            binding.switchToneColors.isChecked = enabled
                        }
                        renderToneColorPreview(enabled)
                    }
                }
                launch {
                    settingsManager.sfxEnabled.collect { enabled ->
                        if (binding.switchSfx.isChecked != enabled) {
                            binding.switchSfx.isChecked = enabled
                        }
                        binding.layoutSfxVolumeRow.alpha = if (enabled) 1.0f else 0.4f
                        binding.sliderSfxVolume.isEnabled = enabled
                        binding.btnTestSfx.isEnabled = enabled
                    }
                }
                launch {
                    settingsManager.sfxVolume.collect { volume ->
                        val stepVal = (((volume * 100f) / 5f).roundToInt() * 5).coerceIn(0, 100)
                        if (binding.sliderSfxVolume.value.roundToInt() != stepVal) {
                            binding.sliderSfxVolume.value = stepVal.toFloat()
                        }
                        binding.tvSfxVolumeValue.text = "$stepVal%"
                    }
                }
                launch {
                    settingsManager.ttsVolume.collect { volume ->
                        val stepVal = (((volume * 100f) / 5f).roundToInt() * 5).coerceIn(0, 100)
                        if (binding.sliderTtsVolume.value.roundToInt() != stepVal) {
                            binding.sliderTtsVolume.value = stepVal.toFloat()
                        }
                        binding.tvTtsVolumeValue.text = "$stepVal%"
                    }
                }
                launch {
                    settingsManager.ttsSpeechRate.collect { rate ->
                        renderTtsSpeed(rate)
                    }
                }
                launch {
                    settingsManager.ttsVoiceGender.collect { gender ->
                        renderTtsVoiceGender(gender)
                    }
                }
                launch {
                    combine(
                        settingsManager.devTtsEngineMode,
                        settingsManager.edgeTtsLockedVersionCode,
                        settingsManager.edgeTtsLockedReason,
                        settingsManager.edgeTtsCooldownUntilMs,
                        TtsHelper.lastPlaybackStatus,
                    ) { mode, _, _, _, playbackStatus ->
                        mode to playbackStatus
                    }.collect { (mode, playbackStatus) ->
                        renderDevTtsControls(settingsManager, mode, playbackStatus)
                    }
                }
                launch {
                    settingsManager.speakingChallengesEnabled.collect { enabled ->
                        if (binding.switchSpeakingChallenges.isChecked != enabled) {
                            binding.switchSpeakingChallenges.isChecked = enabled
                        }
                    }
                }
                launch {
                    settingsManager.autoPlayListening.collect { enabled ->
                        if (binding.switchAutoPlayListening.isChecked != enabled) {
                            binding.switchAutoPlayListening.isChecked = enabled
                        }
                    }
                }
                launch {
                    settingsManager.hapticsEnabled.collect { enabled ->
                        if (binding.switchHaptics.isChecked != enabled) {
                            binding.switchHaptics.isChecked = enabled
                        }
                    }
                }
                launch {
                    settingsManager.reducedMotionEnabled.collect { enabled ->
                        if (binding.switchReducedMotion.isChecked != enabled) {
                            binding.switchReducedMotion.isChecked = enabled
                        }
                    }
                }
                launch {
                    val switchSnowfall = _binding?.root?.findViewById<SwitchMaterial>(R.id.switch_ambient_snowfall)
                    settingsManager.snowfallEnabled.collect { enabled ->
                        if (switchSnowfall != null && switchSnowfall.isChecked != enabled) {
                            switchSnowfall.isChecked = enabled
                        }
                    }
                }
                launch {
                    settingsManager.keepScreenAwake.collect { enabled ->
                        if (binding.switchKeepScreenAwake.isChecked != enabled) {
                            binding.switchKeepScreenAwake.isChecked = enabled
                        }
                    }
                }
                launch {
                    settingsManager.devModeUnlocked.collect { unlocked ->
                        binding.layoutDevToolsSection.visibility = if (unlocked) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    settingsManager.selectedMode.collect { mode ->
                        val resolved = ResolvedQuestionEngine.resolve(
                            configuredMode = mode,
                            isMlModelReady = settingsManager.isMlCatModelAvailable,
                        )
                        renderEngineSelection(resolved)
                    }
                }
                launch {
                    settingsManager.customBaseUrl.collect { customUrl ->
                        renderEffectiveServerUrl(customUrl)
                    }
                }
            }
        }
    }

    private fun initPreviewTts() {
        tts = TextToSpeech(requireContext().applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                isTtsReady = res != TextToSpeech.LANG_MISSING_DATA &&
                    res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    private fun bindPlayerPreferences(settingsManager: EngineSettingsManager) {
        val selectLanguage = { mode: AppLanguageMode, toastRes: Int, view: View ->
            if (settingsManager.appLanguageMode.value != mode) {
                HapticHelper.light(view, settingsManager)
                showHqToast(getString(toastRes))
                settingsManager.applyAppLanguage(mode)
            }
        }
        binding.btnLangSystem.setOnClickListener {
            selectLanguage(AppLanguageMode.SYSTEM, R.string.settings_toast_lang_system, it)
        }
        binding.btnLangEnglish.setOnClickListener {
            selectLanguage(AppLanguageMode.ENGLISH, R.string.settings_toast_lang_en, it)
        }
        binding.btnLangChinese.setOnClickListener {
            selectLanguage(AppLanguageMode.CHINESE, R.string.settings_toast_lang_zh, it)
        }

        binding.cardThemeLegacy.setOnClickListener {
            if (settingsManager.uiThemeMode.value != UiThemeMode.LEGACY) {
                HapticHelper.light(it, settingsManager)
                settingsManager.setUiThemeMode(UiThemeMode.LEGACY)
                requireActivity().recreate()
            }
        }
        binding.cardThemeModern.setOnClickListener {
            if (settingsManager.uiThemeMode.value != UiThemeMode.MODERN) {
                HapticHelper.light(it, settingsManager)
                settingsManager.setUiThemeMode(UiThemeMode.MODERN)
                requireActivity().recreate()
            }
        }
        binding.switchToneColors.setOnCheckedChangeListener { _, isChecked ->
            if (settingsManager.toneColorsEnabled.value != isChecked) {
                settingsManager.setToneColorsEnabled(isChecked)
            }
        }

        binding.switchSfx.setOnCheckedChangeListener { _, isChecked ->
            if (settingsManager.sfxEnabled.value != isChecked) {
                settingsManager.setSfxEnabled(isChecked)
            }
        }
        binding.sliderSfxVolume.addOnChangeListener { _, value, fromUser ->
            val pct = value.roundToInt().coerceIn(0, 100)
            binding.tvSfxVolumeValue.text = "$pct%"
            if (fromUser) {
                settingsManager.setSfxVolume(pct / 100f)
            }
        }
        binding.btnTestSfx.setOnClickListener {
            HapticHelper.light(it, settingsManager)
            appContainer.soundPlayer.play(Sfx.COIN)
        }

        binding.sliderTtsVolume.addOnChangeListener { _, value, fromUser ->
            val pct = value.roundToInt().coerceIn(0, 100)
            binding.tvTtsVolumeValue.text = "$pct%"
            if (fromUser) {
                settingsManager.setTtsVolume(pct / 100f)
            }
        }

        binding.sliderTtsSpeed.addOnChangeListener { _, value, fromUser ->
            val stepPct = value.roundToInt().coerceIn(60, 130)
            val rate = stepPct / 100f
            binding.tvTtsSpeedValue.text = String.format(Locale.US, "%.2f×", rate)
            if (fromUser) {
                settingsManager.setTtsSpeechRate(rate)
            }
        }
        binding.btnTestTts.setOnClickListener {
            val edgeAvailable = TtsHelper.canAttemptEdgeTts(settingsManager)
            if (!edgeAvailable && !isTtsReady) {
                showHqToast(getString(R.string.settings_tts_initializing))
                return@setOnClickListener
            }
            if (settingsManager.ttsVolume.value <= 0.001f) {
                showHqToast(getString(R.string.settings_tts_muted))
                return@setOnClickListener
            }
            TtsHelper.speakMandarin(
                tts = if (isTtsReady) tts else null,
                text = "你好，欢迎来到 MaoCAT！",
                settings = settingsManager,
                utteranceId = "hsk_settings_test_${System.currentTimeMillis()}",
                onErrorToast = { msg -> showHqToast(msg) },
            )
        }

        binding.btnTtsSlow.setOnClickListener {
            settingsManager.setTtsSpeechRate(0.70f)
        }
        binding.btnTtsNormal.setOnClickListener {
            settingsManager.setTtsSpeechRate(0.85f)
        }
        binding.btnTtsFast.setOnClickListener {
            settingsManager.setTtsSpeechRate(1.00f)
        }

        binding.btnTtsVoiceFemale.setOnClickListener {
            HapticHelper.light(it, settingsManager)
            settingsManager.setTtsVoiceGender(TtsVoiceGender.FEMALE)
        }
        binding.btnTtsVoiceMale.setOnClickListener {
            HapticHelper.light(it, settingsManager)
            settingsManager.setTtsVoiceGender(TtsVoiceGender.MALE)
        }

        binding.switchSpeakingChallenges.setOnCheckedChangeListener { _, isChecked ->
            if (settingsManager.speakingChallengesEnabled.value != isChecked) {
                settingsManager.setSpeakingChallengesEnabled(isChecked)
            }
        }
        binding.switchAutoPlayListening.setOnCheckedChangeListener { _, isChecked ->
            if (settingsManager.autoPlayListening.value != isChecked) {
                settingsManager.setAutoPlayListening(isChecked)
            }
        }
        binding.switchHaptics.setOnCheckedChangeListener { v, isChecked ->
            if (settingsManager.hapticsEnabled.value != isChecked) {
                settingsManager.setHapticsEnabled(isChecked)
                if (isChecked) HapticHelper.light(v, settingsManager)
            }
        }
        binding.switchReducedMotion.setOnCheckedChangeListener { _, isChecked ->
            if (settingsManager.reducedMotionEnabled.value != isChecked) {
                settingsManager.setReducedMotionEnabled(isChecked)
            }
        }
        _binding?.root?.findViewById<SwitchMaterial>(R.id.switch_ambient_snowfall)
            ?.setOnCheckedChangeListener { _, isChecked ->
                if (settingsManager.snowfallEnabled.value != isChecked) {
                    settingsManager.setSnowfallEnabled(isChecked)
                }
            }
        binding.switchKeepScreenAwake.setOnCheckedChangeListener { _, isChecked ->
            if (settingsManager.keepScreenAwake.value != isChecked) {
                settingsManager.setKeepScreenAwake(isChecked)
            }
        }

        binding.btnResetSettings.setOnClickListener {
            ModernDialogHelper.createConfirmDialog(
                context = requireContext(),
                title = getString(R.string.settings_reset_dialog_title),
                message = getString(R.string.settings_reset_dialog_msg),
                positiveText = getString(R.string.common_reset),
                negativeText = getString(R.string.common_cancel),
                iconRes = R.drawable.ic_modern_sliders,
                iconTintRes = R.color.modern_crimson,
                isDestructive = true,
                onPositive = {
                    settingsManager.resetPlayerPreferences()
                    showHqToast(getString(R.string.settings_reset_done))
                },
            ).show()
        }
    }

    private fun renderThemePicker(mode: UiThemeMode) {
        val ctx = requireContext()
        val isLegacy = mode == UiThemeMode.LEGACY
        val featuredBg = ctx.resolveAttrRes(R.attr.hqCardFeaturedBg, R.drawable.bg_card_gold_border)
        val normalBg = ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card)
        val activeColor = ContextCompat.getColor(
            ctx,
            if (ctx.isModernTheme()) R.color.modern_accent_ivory else R.color.hq_gold,
        )
        val mutedColor = ContextCompat.getColor(ctx, R.color.hq_text_muted)

        binding.cardThemeLegacy.setBackgroundResource(if (isLegacy) featuredBg else normalBg)
        binding.tvThemeLegacyBadge.text = getString(if (isLegacy) R.string.common_active else R.string.common_select)
        binding.tvThemeLegacyBadge.setTextColor(if (isLegacy) activeColor else mutedColor)

        binding.cardThemeModern.setBackgroundResource(if (!isLegacy) featuredBg else normalBg)
        binding.tvThemeModernBadge.text = getString(if (!isLegacy) R.string.common_active else R.string.common_select)
        binding.tvThemeModernBadge.setTextColor(if (!isLegacy) activeColor else mutedColor)
    }

    private fun renderAppLanguage(mode: AppLanguageMode) {
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val accent = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_accent_ivory else R.color.hq_gold,
        )
        val mutedStroke = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_hairline_strong else R.color.hq_stroke_light,
        )
        val primary = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_text_primary else R.color.hq_text_primary,
        )
        val buttons = listOf(
            binding.btnLangSystem to AppLanguageMode.SYSTEM,
            binding.btnLangEnglish to AppLanguageMode.ENGLISH,
            binding.btnLangChinese to AppLanguageMode.CHINESE,
        )
        for ((btn, target) in buttons) {
            val active = mode == target
            btn.setTextColor(if (active) accent else primary)
            btn.strokeColor = android.content.res.ColorStateList.valueOf(if (active) accent else mutedStroke)
        }
    }

    private fun renderToneColorPreview(enabled: Boolean) {
        val sampleHanzi = "中国好世界"
        val samplePinyin = "zhōng guó hǎo shì jiè"
        val builder = android.text.SpannableStringBuilder()
        builder.append(MandarinToneColorizer.colorizeHanzi(sampleHanzi, samplePinyin, enabled))
        builder.append("  ·  ")
        builder.append(MandarinToneColorizer.colorizePinyin(samplePinyin, enabled))
        binding.tvToneColorPreview.text = builder
    }

    private fun renderTtsSpeed(rate: Float) {
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val accent = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_accent_ivory else R.color.hq_gold,
        )
        val mutedStroke = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_hairline_strong else R.color.hq_stroke_light,
        )
        val primary = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_text_primary else R.color.hq_text_primary,
        )

        val stepPct = (((rate * 100f) / 5f).roundToInt() * 5).coerceIn(60, 130)
        if (binding.sliderTtsSpeed.value.roundToInt() != stepPct) {
            binding.sliderTtsSpeed.value = stepPct.toFloat()
        }
        binding.tvTtsSpeedValue.text = String.format(Locale.US, "%.2f×", rate)

        val buttons = listOf(
            binding.btnTtsSlow to 0.70f,
            binding.btnTtsNormal to 0.85f,
            binding.btnTtsFast to 1.00f,
        )
        for ((btn, target) in buttons) {
            val active = abs(rate - target) < 0.04f
            btn.setTextColor(if (active) accent else primary)
            btn.strokeColor = android.content.res.ColorStateList.valueOf(if (active) accent else mutedStroke)
        }
    }

    private fun renderTtsVoiceGender(gender: TtsVoiceGender) {
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val accent = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_accent_ivory else R.color.hq_gold,
        )
        val mutedStroke = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_hairline_strong else R.color.hq_stroke_light,
        )
        val primary = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_text_primary else R.color.hq_text_primary,
        )

        val femaleActive = gender == TtsVoiceGender.FEMALE
        binding.btnTtsVoiceFemale.setTextColor(if (femaleActive) accent else primary)
        binding.btnTtsVoiceFemale.strokeColor =
            android.content.res.ColorStateList.valueOf(if (femaleActive) accent else mutedStroke)

        binding.btnTtsVoiceMale.setTextColor(if (!femaleActive) accent else primary)
        binding.btnTtsVoiceMale.strokeColor =
            android.content.res.ColorStateList.valueOf(if (!femaleActive) accent else mutedStroke)
    }

    private fun renderDevTtsControls(
        settingsManager: EngineSettingsManager,
        mode: DevTtsEngineMode,
        playbackStatus: String,
    ) {
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val accent = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_accent_ivory else R.color.hq_gold,
        )
        val mutedStroke = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_hairline_strong else R.color.hq_stroke_light,
        )
        val primary = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_text_primary else R.color.hq_text_primary,
        )

        val buttons = listOf(
            binding.btnDevTtsAuto to DevTtsEngineMode.AUTO,
            binding.btnDevTtsEdge to DevTtsEngineMode.FORCE_EDGE,
            binding.btnDevTtsAndroid to DevTtsEngineMode.FORCE_ANDROID,
        )
        for ((btn, target) in buttons) {
            val active = mode == target
            btn.setTextColor(if (active) accent else primary)
            btn.strokeColor = android.content.res.ColorStateList.valueOf(if (active) accent else mutedStroke)
        }

        val lockInfo = when {
            settingsManager.isEdgeTtsLockedForVersion(BuildConfig.VERSION_CODE) ->
                settingsManager.edgeTtsLockedReason.value.ifBlank { "EdgeTTS locked until next app update" }
            settingsManager.isEdgeTtsInCooldown() ->
                settingsManager.edgeTtsLockedReason.value.ifBlank { "EdgeTTS on 30m cooldown" }
            else -> playbackStatus
        }
        binding.tvDevTtsStatus.text = lockInfo
    }

    private fun bindDevModeUnlockFooter(settingsManager: EngineSettingsManager) {
        binding.tvSettingsVersionFooter.setOnClickListener {
            if (settingsManager.devModeUnlocked.value) {
                showHqToast(getString(R.string.dev_already_active))
                return@setOnClickListener
            }
            val now = System.currentTimeMillis()
            if (now - lastFooterTapMs > 3_000L) {
                footerTapCount = 0
            }
            lastFooterTapMs = now
            footerTapCount++
            if (footerTapCount >= 5) {
                footerTapCount = 0
                showDevModePasscodeDialog(settingsManager)
            } else if (footerTapCount >= 3) {
                showHqToast(getString(R.string.dev_more_taps_fmt, 5 - footerTapCount))
            }
        }

        binding.btnLockDevMode.setOnClickListener {
            ModernDialogHelper.createConfirmDialog(
                context = requireContext(),
                title = getString(R.string.dev_exit_dialog_title),
                message = getString(R.string.dev_exit_dialog_msg),
                positiveText = getString(R.string.dev_exit_confirm),
                negativeText = getString(R.string.common_cancel),
                iconRes = R.drawable.ic_modern_terminal,
                iconTintRes = R.color.modern_crimson,
                isDestructive = true,
                onPositive = {
                    viewLifecycleOwner.lifecycleScope.launch {
                        val res = appContainer.playerRepository.exitDevMode()
                        if (!isAdded) return@launch
                        TtsHelper.refreshStatusSnapshot(settingsManager)
                        when (res) {
                            is Resource.Success -> showHqToast(res.data.message)
                            is Resource.Error -> showHqToast(res.message)
                            Resource.Loading -> Unit
                        }
                    }
                },
            ).show()
        }
    }

    private fun showDevModePasscodeDialog(settingsManager: EngineSettingsManager) {
        val ctx = requireContext()
        val dp = { v: Int -> (v * resources.displayMetrics.density).toInt() }

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(12), dp(22), dp(4))
        }

        val tvHint = TextView(ctx).apply {
            text = getString(R.string.dev_unlock_hint)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_secondary))
            textSize = 12.5f
        }
        container.addView(tvHint)

        val tilPass = TextInputLayout(ctx).apply {
            hint = getString(R.string.dev_passcode_hint)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setPadding(0, dp(12), 0, 0)
        }
        val etPass = TextInputEditText(tilPass.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            maxLines = 1
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
        }
        tilPass.addView(etPass)
        container.addView(tilPass)

        val tilUrl = TextInputLayout(ctx).apply {
            hint = getString(R.string.dev_url_override_hint)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setPadding(0, dp(10), 0, 0)
        }
        val etUrl = TextInputEditText(tilUrl.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            maxLines = 1
            setText(settingsManager.getCustomBaseUrl())
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
        }
        tilUrl.addView(etUrl)
        container.addView(tilUrl)

        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(getString(R.string.dev_unlock_title))
            .setView(container)
            .setNegativeButton(getString(R.string.common_cancel), null)
            .setPositiveButton(getString(R.string.dev_verify), null)
            .create()

        dialog.setOnShowListener {
            if (ctx.isModernTheme()) {
                dialog.window?.setBackgroundDrawableResource(R.drawable.bg_modern_dialog)
                dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE)
                    ?.setTextColor(ContextCompat.getColor(ctx, R.color.modern_text_secondary))
                dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                    ?.setTextColor(ContextCompat.getColor(ctx, R.color.modern_accent_ivory))
            }
            val verifyBtn = dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
            verifyBtn.setOnClickListener {
                val passcode = etPass.text?.toString().orEmpty()
                if (passcode.isBlank()) {
                    tilPass.error = getString(R.string.dev_passcode_required)
                    return@setOnClickListener
                }
                val previousUrl = settingsManager.getCustomBaseUrl()
                val rawUrl = etUrl.text?.toString().orEmpty()
                if (rawUrl != previousUrl && settingsManager.setCustomBaseUrl(rawUrl) == null) {
                    tilUrl.error = getString(R.string.dev_invalid_url)
                    return@setOnClickListener
                }
                tilPass.error = null
                tilUrl.error = null
                verifyBtn.isEnabled = false
                verifyBtn.text = getString(R.string.dev_verifying)

                viewLifecycleOwner.lifecycleScope.launch {
                    val res = appContainer.playerRepository.verifyDevMode(passcode)
                    if (!isAdded) return@launch
                    verifyBtn.isEnabled = true
                    verifyBtn.text = getString(R.string.dev_verify)
                    when (res) {
                        is Resource.Success -> {
                            showHqToast(res.data.message)
                            dialog.dismiss()
                        }
                        is Resource.Error -> {
                            settingsManager.setCustomBaseUrl(previousUrl)
                            tilPass.error = readableError(res.message)
                        }
                        Resource.Loading -> {}
                    }
                }
            }
        }
        dialog.show()
    }

    private fun bindDevToolsControls(settingsManager: EngineSettingsManager) {
        binding.cardEngineRuleBased.setOnClickListener {
            if (settingsManager.selectedMode.value != QuestionEngineMode.RULE_BASED) {
                settingsManager.setSelectedMode(QuestionEngineMode.RULE_BASED)
                showHqToast("Question engine switched to Engine A (Rule-Based)")
            }
        }

        binding.cardEngineMlCat.setOnClickListener {
            if (settingsManager.selectedMode.value != QuestionEngineMode.ML_CAT) {
                settingsManager.setSelectedMode(QuestionEngineMode.ML_CAT)
                val msg = if (settingsManager.isMlCatModelAvailable) {
                    "Question engine switched to Engine B (ML Adaptive CAT)"
                } else {
                    "ML CAT selected (pending .tflite model — using Engine A fallback)"
                }
                showHqToast(msg)
            }
        }

        bindDevTtsControls(settingsManager)
        bindSensorStatus()
        bindServerUrlControls(settingsManager)
    }

    private fun bindDevTtsControls(settingsManager: EngineSettingsManager) {
        binding.btnDevTtsAuto.setOnClickListener {
            HapticHelper.light(it, settingsManager)
            settingsManager.setDevTtsEngineMode(DevTtsEngineMode.AUTO)
            TtsHelper.refreshStatusSnapshot(settingsManager)
            showHqToast("Voice Engine: Hybrid (EdgeTTS -> Upgraded Fallback)")
        }
        binding.btnDevTtsEdge.setOnClickListener {
            HapticHelper.light(it, settingsManager)
            settingsManager.setDevTtsEngineMode(DevTtsEngineMode.FORCE_EDGE)
            TtsHelper.refreshStatusSnapshot(settingsManager)
            showHqToast("Voice Engine: EdgeTTS 24kHz Only")
        }
        binding.btnDevTtsAndroid.setOnClickListener {
            HapticHelper.light(it, settingsManager)
            settingsManager.setDevTtsEngineMode(DevTtsEngineMode.FORCE_ANDROID)
            TtsHelper.refreshStatusSnapshot(settingsManager)
            showHqToast("Voice Engine: Upgraded Native Android TTS (Default)")
        }
        binding.btnDevTtsResetLock.setOnClickListener {
            HapticHelper.light(it, settingsManager)
            TtsHelper.resetEdgeTtsAndCache(settingsManager)
            showHqToast(getString(R.string.dev_voice_reset_toast))
        }
    }

    private fun bindServerUrlControls(settingsManager: EngineSettingsManager) {
        val currentCustom = settingsManager.getCustomBaseUrl()
        binding.etCustomServerUrl.setText(currentCustom)
        renderEffectiveServerUrl(currentCustom)

        val saveAction = {
            val rawInput = binding.etCustomServerUrl.text?.toString().orEmpty()
            val normalized = settingsManager.setCustomBaseUrl(rawInput)
            if (normalized == null) {
                showHqToast("Invalid URL format. Example: https://abc.ngrok-free.dev")
            } else if (normalized.isEmpty()) {
                showHqToast("Custom server URL cleared; using default")
            } else {
                binding.etCustomServerUrl.setText(normalized)
                showHqToast("Server URL updated: $normalized")
            }
        }

        binding.btnSaveServerUrl.setOnClickListener { saveAction() }
        binding.etCustomServerUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                saveAction()
                true
            } else {
                false
            }
        }

        binding.btnResetServerUrl.setOnClickListener {
            settingsManager.setCustomBaseUrl("")
            binding.etCustomServerUrl.setText("")
            showHqToast("Server URL reset to default")
        }
    }

    private fun renderEffectiveServerUrl(customUrl: String) {
        val defaultUrl = com.faldo.hsk_quest.data.remote.RetrofitClient.resolveDefaultBaseUrl()
        binding.tvEffectiveServerUrl.text = if (customUrl.isNotBlank()) {
            getString(R.string.dev_url_override_active_fmt, customUrl)
        } else {
            getString(R.string.dev_url_default_active_fmt, defaultUrl)
        }
    }

    private fun renderEngineSelection(resolved: ResolvedQuestionEngine) {
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val featuredBg = ctx.resolveAttrRes(R.attr.hqCardFeaturedBg, R.drawable.bg_card_gold_border)
        val normalBg = ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card)
        val activeColor = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_accent_ivory else R.color.hq_gold,
        )
        val jadeColor = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_jade else R.color.hq_jade,
        )
        val violetColor = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_violet else R.color.hq_violet,
        )
        val mutedColor = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_text_muted else R.color.hq_text_muted,
        )

        val isRuleSelected = resolved.configuredMode == QuestionEngineMode.RULE_BASED

        binding.cardEngineRuleBased.setBackgroundResource(
            if (isRuleSelected) featuredBg else normalBg
        )
        binding.cardEngineMlCat.setBackgroundResource(
            if (!isRuleSelected) featuredBg else normalBg
        )

        binding.tvRuleRadio.text = if (isRuleSelected) "●" else "○"
        binding.tvRuleRadio.setTextColor(if (isRuleSelected) activeColor else mutedColor)

        binding.tvMlRadio.text = if (!isRuleSelected) "●" else "○"
        binding.tvMlRadio.setTextColor(if (!isRuleSelected) activeColor else mutedColor)

        binding.tvRuleStatusPill.text = when {
            isRuleSelected -> getString(R.string.common_active)
            resolved.isFallbackToRuleBased -> getString(R.string.dev_ml_fallback_active)
            else -> getString(R.string.common_ready)
        }
        binding.tvRuleStatusPill.setTextColor(jadeColor)

        if (resolved.isMlModelReady) {
            binding.tvMlStatusPill.text = getString(if (!isRuleSelected) R.string.common_active else R.string.common_ready)
            binding.tvMlStatusPill.setTextColor(jadeColor)
        } else {
            binding.tvMlStatusPill.text = getString(R.string.dev_ml_pending)
            binding.tvMlStatusPill.setTextColor(violetColor)
        }

        binding.tvSettingsActiveBadge.text = resolved.formatCompactBadge()
        binding.bannerMlFallbackNotice.visibility =
            if (resolved.isFallbackToRuleBased) View.VISIBLE else View.GONE
    }

    private fun bindSensorStatus() {
        val ctx = requireContext()
        val jadeColor = ContextCompat.getColor(ctx, R.color.hq_jade)
        val mutedColor = ContextCompat.getColor(ctx, R.color.hq_text_secondary)

        val isHwReady = appContainer.tfliteRecognizer?.isReady == true
        binding.tvHandwritingAiStatus.text = if (isHwReady) "Active (MobileNetV2 TFLite)" else "Heuristic Fallback"
        binding.tvHandwritingAiStatus.setTextColor(if (isHwReady) jadeColor else mutedColor)

        val isToneReady = appContainer.mandarinToneEvaluator != null
        binding.tvSpeakingAiStatus.text = if (isToneReady) "Active (ToneNet TFLite)" else "Android STT Fallback"
        binding.tvSpeakingAiStatus.setTextColor(if (isToneReady) jadeColor else mutedColor)
    }

    private fun bindAppUpdatesSection(settingsManager: EngineSettingsManager) {
        val updateManager = appContainer.appUpdateManager
        binding.tvUpdateCurrentVersion.text = getString(R.string.settings_update_installed_fmt, BuildConfig.VERSION_NAME)
        binding.btnCheckUpdates.attachSpringPress(settingsManager)
        binding.btnUpdateInstallHere.attachSpringPress(settingsManager)
        binding.btnUpdateOpenGithub.attachSpringPress(settingsManager)

        binding.btnCheckUpdates.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val result = updateManager.checkForUpdate(force = true)
                when (result) {
                    is UpdateCheckState.UpToDate -> showHqToast(result.message)
                    is UpdateCheckState.Error -> showHqToast(result.message)
                    else -> Unit
                }
            }
        }

        binding.btnUpdateInstallHere.setOnClickListener {
            val currentDownload = updateManager.downloadState.value
            if (currentDownload is DownloadState.ReadyToInstall && currentDownload.apkFile.exists()) {
                val launched = updateManager.launchInstaller(requireContext(), currentDownload.apkFile)
                if (!launched) {
                    showHqToast(getString(R.string.settings_update_allow_install))
                }
                return@setOnClickListener
            }

            val available = (updateManager.updateState.value as? UpdateCheckState.UpdateAvailable)?.info
            val apkAsset = available?.apkAsset
            if (apkAsset == null) {
                showHqToast(getString(R.string.settings_update_no_apk))
                updateManager.openGitHubReleases(
                    requireContext(),
                    available?.htmlUrl ?: BuildConfig.GITHUB_RELEASES_WEB_URL,
                )
                return@setOnClickListener
            }

            if (activeDownloadJob?.isActive == true) return@setOnClickListener
            activeDownloadJob = viewLifecycleOwner.lifecycleScope.launch {
                val outcome = updateManager.downloadApk(apkAsset)
                if (outcome is DownloadState.ReadyToInstall && isAdded) {
                    val launched = updateManager.launchInstaller(requireContext(), outcome.apkFile)
                    if (!launched) {
                        showHqToast(getString(R.string.settings_update_allow_install))
                    }
                } else if (outcome is DownloadState.Failed && isAdded) {
                    showHqToast(outcome.message)
                }
            }
        }

        binding.btnUpdateOpenGithub.setOnClickListener {
            val available = (updateManager.updateState.value as? UpdateCheckState.UpdateAvailable)?.info
            updateManager.openGitHubReleases(
                requireContext(),
                available?.htmlUrl ?: BuildConfig.GITHUB_RELEASES_WEB_URL,
            )
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    updateManager.updateState.collect { state ->
                        val isModern = requireContext().isModernTheme()
                        val jadeColor = ContextCompat.getColor(
                            requireContext(),
                            if (isModern) R.color.modern_jade else R.color.hq_jade,
                        )
                        val secondaryColor = ContextCompat.getColor(
                            requireContext(),
                            if (isModern) R.color.modern_text_secondary else R.color.hq_text_secondary,
                        )
                        val crimsonColor = ContextCompat.getColor(
                            requireContext(),
                            if (isModern) R.color.modern_crimson else R.color.hq_crimson,
                        )

                        when (state) {
                            is UpdateCheckState.Idle -> {
                                binding.btnCheckUpdates.isEnabled = true
                                binding.btnCheckUpdates.text = getString(R.string.settings_update_check_btn)
                                binding.tvUpdateStatus.text = getString(R.string.settings_update_default_sub)
                                binding.tvUpdateStatus.setTextColor(secondaryColor)
                                binding.tvUpdateChangelog.visibility = View.GONE
                                binding.layoutUpdateActions.visibility = View.GONE
                            }
                            is UpdateCheckState.Checking -> {
                                binding.btnCheckUpdates.isEnabled = false
                                binding.btnCheckUpdates.text = getString(R.string.settings_update_checking_btn)
                                binding.tvUpdateStatus.text = getString(R.string.settings_update_contacting)
                                binding.tvUpdateStatus.setTextColor(secondaryColor)
                            }
                            is UpdateCheckState.UpToDate -> {
                                binding.btnCheckUpdates.isEnabled = true
                                binding.btnCheckUpdates.text = getString(R.string.settings_update_check_btn)
                                binding.tvUpdateStatus.text = state.message
                                binding.tvUpdateStatus.setTextColor(jadeColor)
                                binding.tvUpdateChangelog.visibility = View.GONE
                                binding.layoutUpdateActions.visibility = View.GONE
                            }
                            is UpdateCheckState.UpdateAvailable -> {
                                val info = state.info
                                binding.btnCheckUpdates.isEnabled = true
                                binding.btnCheckUpdates.text = getString(R.string.settings_update_recheck_btn)
                                val sizeText = info.apkAsset?.sizeBytes?.takeIf { it > 0L }?.let {
                                    " (${AppUpdateVersionHelper.formatBytes(it)})"
                                }.orEmpty()
                                binding.tvUpdateStatus.text = getString(
                                    R.string.settings_update_available_fmt,
                                    info.tagName,
                                    sizeText,
                                )
                                binding.tvUpdateStatus.setTextColor(jadeColor)

                                val notes = info.releaseNotes.trim()
                                if (notes.isNotEmpty()) {
                                    binding.tvUpdateChangelog.visibility = View.VISIBLE
                                    binding.tvUpdateChangelog.text = notes.take(450)
                                } else {
                                    binding.tvUpdateChangelog.visibility = View.GONE
                                }
                                binding.layoutUpdateActions.visibility = View.VISIBLE
                            }
                            is UpdateCheckState.Error -> {
                                binding.btnCheckUpdates.isEnabled = true
                                binding.btnCheckUpdates.text = getString(R.string.common_retry)
                                binding.tvUpdateStatus.text = state.message
                                binding.tvUpdateStatus.setTextColor(crimsonColor)
                                binding.tvUpdateChangelog.visibility = View.GONE
                                binding.layoutUpdateActions.visibility = View.GONE
                            }
                        }
                    }
                }

                launch {
                    updateManager.downloadState.collect { dl ->
                        when (dl) {
                            is DownloadState.Idle -> {
                                binding.progressUpdateDownload.visibility = View.GONE
                                binding.tvUpdateDownloadStatus.visibility = View.GONE
                                binding.btnUpdateInstallHere.isEnabled = true
                                binding.btnUpdateInstallHere.text = getString(R.string.settings_update_install_here)
                            }
                            is DownloadState.Downloading -> {
                                binding.progressUpdateDownload.visibility = View.VISIBLE
                                binding.progressUpdateDownload.isIndeterminate = dl.totalBytes <= 0L
                                binding.progressUpdateDownload.progress = dl.percent
                                binding.tvUpdateDownloadStatus.visibility = View.VISIBLE
                                binding.tvUpdateDownloadStatus.text = if (dl.totalBytes > 0L) {
                                    getString(
                                        R.string.settings_update_downloading_fmt,
                                        dl.percent,
                                        AppUpdateVersionHelper.formatBytes(dl.downloadedBytes),
                                        AppUpdateVersionHelper.formatBytes(dl.totalBytes),
                                    )
                                } else {
                                    getString(
                                        R.string.settings_update_downloading_unknown_fmt,
                                        AppUpdateVersionHelper.formatBytes(dl.downloadedBytes),
                                    )
                                }
                                binding.btnUpdateInstallHere.isEnabled = false
                                binding.btnUpdateInstallHere.text = getString(R.string.settings_update_downloading_btn)
                            }
                            is DownloadState.ReadyToInstall -> {
                                binding.progressUpdateDownload.visibility = View.GONE
                                binding.tvUpdateDownloadStatus.visibility = View.VISIBLE
                                binding.tvUpdateDownloadStatus.text = getString(R.string.settings_update_ready)
                                binding.btnUpdateInstallHere.isEnabled = true
                                binding.btnUpdateInstallHere.text = getString(R.string.settings_update_install_apk)
                            }
                            is DownloadState.Failed -> {
                                binding.progressUpdateDownload.visibility = View.GONE
                                binding.tvUpdateDownloadStatus.visibility = View.VISIBLE
                                binding.tvUpdateDownloadStatus.text = dl.message
                                binding.btnUpdateInstallHere.isEnabled = true
                                binding.btnUpdateInstallHere.text = getString(R.string.settings_update_retry_install)
                            }
                        }
                    }
                }
            }
        }

        if (arguments?.getBoolean(ARG_SCROLL_TO_UPDATES, false) == true) {
            arguments?.remove(ARG_SCROLL_TO_UPDATES)
            binding.settingsRoot.post {
                if (_binding != null) {
                    binding.settingsRoot.smoothScrollTo(0, binding.cardAppUpdates.top)
                }
            }
        }
    }

    companion object {
        const val ARG_SCROLL_TO_UPDATES = "scroll_to_updates"
    }

    override fun onDestroyView() {
        super.onDestroyView()
        TtsHelper.stopAll(tts)
        tts?.shutdown()
        tts = null
        isTtsReady = false
        _binding = null
    }
}
