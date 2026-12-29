package com.faldo.hsk_quest.ui.battle

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.BattleResultResponse
import com.faldo.hsk_quest.data.model.BattleState
import com.faldo.hsk_quest.data.model.PetItem
import com.faldo.hsk_quest.databinding.FragmentBattleBinding
import com.faldo.hsk_quest.databinding.SheetBattleResultBinding
import com.faldo.hsk_quest.engine.AudioNoiseLevel
import com.faldo.hsk_quest.engine.BattleQuestion
import com.faldo.hsk_quest.engine.DamageCalculator
import com.faldo.hsk_quest.engine.PetBuffCatalog
import com.faldo.hsk_quest.engine.QuestionType
import com.faldo.hsk_quest.ui.theme.ModernDialogHelper
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernSheetChrome
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrColor
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrRes
import com.faldo.hsk_quest.util.HapticHelper
import com.faldo.hsk_quest.util.MandarinToneColorizer
import com.faldo.hsk_quest.util.Sfx
import com.faldo.hsk_quest.util.SpriteAnimator
import com.faldo.hsk_quest.util.TtsHelper
import com.faldo.hsk_quest.util.UiLocaleMapper
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.showHqToast
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Core battle arena fragment for multi-modal flashcard combat.
 * Handles Pipoya monster sprites and slash VFX, Mandarin TTS/STT controls,
 * quick elixir healing, timer countdowns, low HP flee prompts, and battle results.
 */
class BattleFragment : Fragment() {

    private var _binding: FragmentBattleBinding? = null
    private val binding get() = _binding!!

    private val viewModel: BattleViewModel by viewModels {
        BattleViewModel.factory(
            hskJsonLoader = appContainer.hskJsonLoader,
            battleRepository = appContainer.battleRepository,
            playerRepository = appContainer.playerRepository,
            petRepository = appContainer.petRepository,
            stageRepository = appContainer.stageRepository,
            shopRepository = appContainer.shopRepository,
            vocabMasteryDao = appContainer.vocabMasteryDao,
            tokenManager = appContainer.tokenManager,
            toneEvaluator = null,
            questionDeckManager = appContainer.questionDeckManager,
            engineSettingsManager = appContainer.engineSettingsManager,
            catQuestionScheduler = null,
            battleSyncManager = appContainer.battleSyncManager,
            toneEvaluatorProvider = { appContainer.mandarinToneEvaluator },
            catQuestionSchedulerProvider = { appContainer.catQuestionScheduler },
        )
    }

    private var spriteAnimator: SpriteAnimator? = null
    private var currentMonsterSpriteKey: String? = null
    private var petSpriteAnimator: SpriteAnimator? = null
    private var petAttackResetRunnable: Runnable? = null
    private val bagPotionAnimators = mutableListOf<SpriteAnimator>()
    private var didDrinkInBagSession: Boolean = false
    private var isLoadingOverlayActive: Boolean = false
    private var loadingDismissRunnable: Runnable? = null
    private var idleBreathingAnimator: ObjectAnimator? = null
    private var lowHpDialog: AlertDialog? = null
    private var resultBottomSheet: BottomSheetDialog? = null

    private var tts: TextToSpeech? = null
    private var isTtsReady: Boolean = false
    private var isChineseTtsSupported: Boolean = true
    private var pendingTtsText: String? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isSpeechRecognizerActive: Boolean = false
    private val pcmAudioRecorder = Pcm16kAudioRecorder()
    private var isToneEvaluating: Boolean = false

    private var currentQuestion: BattleQuestion? = null
    private var lastRenderedQuestion: BattleQuestion? = null
    private var lastAnimatedTurnKey: String? = null
    private var isAnswerLocked: Boolean = false
    private val isModern: Boolean
        get() = context?.isModernTheme() == true

    private val audioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startSpeakingCapture()
        } else {
            showHqToast(getString(R.string.battle_mic_declined))
            viewModel.disableSpeakingForBattle()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_battle_modern
        } else {
            R.layout.fragment_battle
        }
        val root = inflater.inflate(layoutRes, container, false)
        _binding = FragmentBattleBinding.bind(root)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val areaId = arguments?.getInt(ARG_AREA_ID, 1) ?: 1
        val monsterTypeStr = arguments?.getString(ARG_MONSTER_TYPE) ?: "normal"
        val monsterIndex = arguments?.getInt(ARG_MONSTER_INDEX, 1) ?: 1

        val localizedType = when (monsterTypeStr.lowercase()) {
            "normal" -> getString(R.string.battle_monster_normal)
            "elite" -> getString(R.string.battle_monster_elite)
            else -> monsterTypeStr.replaceFirstChar { it.uppercase() }
        }
        val stageLabel = when {
            isModern && monsterTypeStr.lowercase() == "boss" -> getString(R.string.battle_stage_boss_fmt, areaId)
            isModern -> getString(R.string.battle_stage_fmt, areaId, localizedType, monsterIndex)
            monsterTypeStr.lowercase() == "boss" -> "HSK $areaId · 👑 Gatekeeper Boss"
            else -> "HSK $areaId · $localizedType #$monsterIndex"
        }
        binding.tvStageLabel.text = stageLabel

        val enrageIconSize = (18 * resources.displayMetrics.density).toInt()
        ContextCompat.getDrawable(requireContext(), R.drawable.ic_vfx_enrage_flame)?.let { flame ->
            flame.setBounds(0, 0, enrageIconSize, enrageIconSize)
            binding.tvBossEnrage.setCompoundDrawablesRelative(flame, null, null, null)
            binding.tvBossEnrage.compoundDrawablePadding = enrageIconSize / 3
        }

        showBattleLoadingOverlay(stageLabel)
        initTextToSpeech()
        binding.ivMonsterSprite.setImageDrawable(null)
        setupOptionButtons()
        setupMultimodalAndElixirControls()
        setupFleeButton()
        attachModernBattleInteractions()
        observeViewModel(areaId, monsterTypeStr, monsterIndex)

        viewModel.startBattle(areaId, monsterTypeStr, monsterIndex)
    }

    override fun onResume() {
        super.onResume()
        if (appContainer.engineSettingsManager.keepScreenAwake.value) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onPause() {
        super.onPause()
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        TtsHelper.stopAll(tts)
    }

    private var isMinimumLoadingElapsed: Boolean = false
    private var hasDismissedInitialOverlay: Boolean = false

    private fun showBattleLoadingOverlay(stageLabel: String) {
        val b = _binding ?: return
        loadingDismissRunnable?.let { b.layoutBattleLoading.removeCallbacks(it) }

        isLoadingOverlayActive = true
        isMinimumLoadingElapsed = false
        hasDismissedInitialOverlay = false
        viewModel.pauseTimerForSpeech()
        applyBattleArenaBlur(enabled = true)

        b.tvLoadingStageTitle.text = if (isModern) getString(R.string.battle_entering_fmt, stageLabel) else "⚔️ Entering $stageLabel..."
        b.tvBattleTip.text = resources.getStringArray(R.array.battle_tips).random()
        b.tvLoadingTapHint.visibility = View.VISIBLE
        b.tvLoadingTapHint.text = if (isModern) getString(R.string.battle_tap_begin) else "Tap anywhere to start battle ›"
        b.layoutBattleLoading.setBackgroundColor(
            if (isModern) Color.argb(242, 8, 9, 13) else Color.argb(215, 14, 14, 18)
        )
        b.layoutBattleLoading.alpha = 1f
        b.layoutBattleLoading.visibility = View.VISIBLE

        b.layoutBattleLoading.setOnClickListener {
            if (!viewModel.isSubmittingResult.value &&
                viewModel.battleState.value != null &&
                viewModel.currentQuestion.value != null
            ) {
                hasDismissedInitialOverlay = true
                dismissBattleLoadingOverlay()
            }
        }

        val runnable = Runnable {
            isMinimumLoadingElapsed = true
            maybeDismissInitialLoadingOverlay()
        }
        loadingDismissRunnable = runnable
        b.layoutBattleLoading.postDelayed(runnable, 180L)
    }

    private fun maybeDismissInitialLoadingOverlay() {
        if (hasDismissedInitialOverlay || viewModel.isSubmittingResult.value) return
        if (!isMinimumLoadingElapsed) return
        if (viewModel.battleState.value == null || viewModel.currentQuestion.value == null) return
        hasDismissedInitialOverlay = true
        dismissBattleLoadingOverlay()
    }

    private fun dismissBattleLoadingOverlay() {
        val b = _binding ?: return
        loadingDismissRunnable?.let { b.layoutBattleLoading.removeCallbacks(it) }
        loadingDismissRunnable = null
        if (!isLoadingOverlayActive && b.layoutBattleLoading.visibility == View.GONE) return

        isLoadingOverlayActive = false
        applyBattleArenaBlur(enabled = false)

        b.layoutBattleLoading.animate()
            .alpha(0f)
            .setDuration(220)
            .withEndAction {
                _binding?.layoutBattleLoading?.visibility = View.GONE
            }
            .start()

        val q = currentQuestion
        if (!isAnswerLocked &&
            q?.type?.isBossListening == true &&
            q.bossListeningStory != null &&
            appContainer.engineSettingsManager.autoPlayListening.value
        ) {
            playBossListeningDialogue(q.bossListeningStory)
        } else if (!isAnswerLocked && b.layoutBattleInventoryPanel.visibility != View.VISIBLE) {
            viewModel.resumeTimerAfterSpeech()
        }
    }

    private fun applyBattleArenaBlur(enabled: Boolean) {
        val b = _binding ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val effect = if (enabled) {
                RenderEffect.createBlurEffect(12f, 12f, Shader.TileMode.CLAMP)
            } else {
                null
            }
            b.cardMonster.setRenderEffect(effect)
            b.cardPlayerStatus.setRenderEffect(effect)
            b.cardQuestion.setRenderEffect(effect)
            b.gridOptions.setRenderEffect(effect)
        }
    }

    private fun initTextToSpeech() {
        tts = TextToSpeech(requireContext().applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                isChineseTtsSupported = res != TextToSpeech.LANG_MISSING_DATA &&
                    res != TextToSpeech.LANG_NOT_SUPPORTED
                isTtsReady = isChineseTtsSupported
                if (isChineseTtsSupported) {
                    tts?.setSpeechRate(appContainer.engineSettingsManager.ttsSpeechRate.value)
                    pendingTtsText?.let { text ->
                        pendingTtsText = null
                        speakMandarin(text)
                    }
                } else {
                    pendingTtsText = null
                    if (!TtsHelper.canAttemptEdgeTts(appContainer.engineSettingsManager)) {
                        _binding?.root?.post {
                            val b = _binding ?: return@post
                            if (currentQuestion?.type?.isListening == true) {
                                b.btnSkipListeningTts.visibility = View.VISIBLE
                            }
                            showHqToast(getString(R.string.battle_tts_missing))
                        }
                    }
                }
            } else {
                isTtsReady = false
                isChineseTtsSupported = false
                pendingTtsText = null
                if (!TtsHelper.canAttemptEdgeTts(appContainer.engineSettingsManager)) {
                    _binding?.root?.post {
                        val b = _binding ?: return@post
                        if (currentQuestion?.type?.isListening == true) {
                            b.btnSkipListeningTts.visibility = View.VISIBLE
                        }
                    }
                }
            }
        }
    }

    private fun speakMandarin(text: String) {
        if (text.isBlank()) return
        val settings = appContainer.engineSettingsManager
        val edgeAvailable = TtsHelper.canAttemptEdgeTts(settings)
        val nativeAvailable = isTtsReady && isChineseTtsSupported
        if (!edgeAvailable && !nativeAvailable) {
            if (!isTtsReady) {
                pendingTtsText = text
            } else {
                showHqToast(getString(R.string.battle_tts_unavailable))
            }
            return
        }
        TtsHelper.speakMandarin(
            tts = if (nativeAvailable) tts else null,
            text = text,
            settings = settings,
            utteranceId = "hsk_battle_tts",
            onErrorToast = { msg -> showHqToast(msg) },
        )
    }

    private fun playBossListeningDialogue(story: com.faldo.hsk_quest.data.local.BossListeningStory) {
        val b = _binding ?: return
        val settings = appContainer.engineSettingsManager
        val edgeAvailable = TtsHelper.canAttemptEdgeTts(settings)
        val nativeAvailable = isTtsReady && isChineseTtsSupported
        if (!edgeAvailable && !nativeAvailable) {
            if (!isTtsReady) {
                b.root.postDelayed({
                    if (_binding != null && currentQuestion?.bossListeningStory?.id == story.id) {
                        playBossListeningDialogue(story)
                    }
                }, 350L)
            } else {
                showHqToast("Mandarin TTS voice unavailable on this device. Tap Skip Audio if needed.")
            }
            return
        }

        TtsHelper.speakDialogueSequence(
            tts = if (nativeAvailable) tts else null,
            lines = story.lines,
            settings = settings,
            onStarted = {
                val inner = _binding ?: return@speakDialogueSequence
                viewModel.pauseTimerForSpeech()
                inner.btnReplayAudio.text = if (isModern) "Playing..." else "🔊 Playing..."
            },
            onComplete = {
                val inner = _binding ?: return@speakDialogueSequence
                inner.btnReplayAudio.text = if (isModern) "Replay" else "🔊 Replay"
                if (!isAnswerLocked &&
                    !isLoadingOverlayActive &&
                    inner.layoutBattleInventoryPanel.visibility != View.VISIBLE
                ) {
                    viewModel.resumeTimerAfterSpeech()
                }
            },
            onErrorToast = { msg -> showHqToast(msg) },
        )
    }

    private fun setupMonsterVisuals(
        areaId: Int,
        monsterTypeStr: String,
        preferredSpriteKey: String? = null,
    ) {
        val clampedArea = areaId.coerceIn(1, 9)
        val fallbackName = when (monsterTypeStr.lowercase()) {
            "boss" -> "monster_boss_$clampedArea"
            "elite" -> "monster_elite_$clampedArea"
            else -> "monster_area_$clampedArea"
        }
        val drawableName = preferredSpriteKey?.takeIf { it.isNotBlank() } ?: fallbackName
        if (drawableName == currentMonsterSpriteKey && spriteAnimator != null) return
        currentMonsterSpriteKey = drawableName

        spriteAnimator?.stop()
        spriteAnimator = null
        idleBreathingAnimator?.cancel()
        idleBreathingAnimator = null

        val pkg = requireContext().packageName
        var resId = resources.getIdentifier(drawableName, "drawable", pkg)
        var resolvedName = drawableName
        if (resId == 0 && drawableName != fallbackName) {
            resId = resources.getIdentifier(fallbackName, "drawable", pkg)
            resolvedName = fallbackName
        }

        if (resId != 0) {
            val cols = when (resolvedName) {
                "monster_elite_9" -> 7
                "monster_boss_9" -> 6
                else -> 4
            }
            spriteAnimator = SpriteAnimator.startHorizontalStripAnimation(
                imageView = binding.ivMonsterSprite,
                drawableRes = resId,
                cols = cols,
                fps = 7,
                scaleFactor = 4,
            )
        } else {
            spriteAnimator = SpriteAnimator.startAnimation(
                imageView = binding.ivMonsterSprite,
                drawableRes = R.drawable.monster_dummy,
                rows = 1,
                cols = 8,
                fps = 8,
            )
        }
    }

    private fun setupMultimodalAndElixirControls() {
        binding.btnQuickElixir.setOnClickListener {
            if (binding.layoutBattleInventoryPanel.visibility == View.VISIBLE) {
                closeBattleInventoryPanel()
            } else {
                openBattleInventoryPanel()
            }
        }

        binding.btnCloseBattleBag.setOnClickListener {
            closeBattleInventoryPanel()
        }

        binding.btnReplayAudio.setOnClickListener {
            val q = currentQuestion ?: return@setOnClickListener
            val story = q.bossListeningStory
            if (q.type.isBossListening && story != null) {
                playBossListeningDialogue(story)
            } else {
                speakMandarin(q.targetTerm.simplified)
            }
        }

        binding.btnSkipListeningTts.setOnClickListener {
            if (!isAnswerLocked) {
                viewModel.skipListeningDueToNoTts()
            }
        }

        binding.btnSkipDelay.setOnClickListener {
            viewModel.skipNextQuestionDelay()
        }

        binding.btnShowPinyinHint.setOnClickListener {
            val q = currentQuestion ?: return@setOnClickListener
            val hint = q.pinyinHint ?: return@setOnClickListener
            viewModel.activatePinyinHintForCurrentQuestion()
            if (q.type.isWriting) {
                val activeSlot = viewModel.writingCharIndex.value
                val slotGuide = q.targetTerm.simplified.trim().getOrNull(activeSlot)?.toString()
                    ?: q.targetTerm.simplified
                binding.canvasBattleWriting.setGuideText(slotGuide)
                binding.tvPromptSub.text = "Trace guide active (${q.targetTerm.pinyin})"
                binding.tvPromptSub.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.hq_gold)
                )
                binding.btnShowPinyinHint.text = if (isModern) "Trace (-50%)" else "💡 Trace Active (-50% DMG)"
            } else {
                val toneEnabled = appContainer.engineSettingsManager.toneColorsEnabled.value
                binding.tvPromptSub.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.hq_gold)
                )
                binding.tvPromptSub.text = MandarinToneColorizer.colorizePinyin(hint, toneEnabled)
                binding.btnShowPinyinHint.text = if (isModern) "Active (-50%)" else "💡 Pinyin Active (-50% DMG)"
            }
            binding.btnShowPinyinHint.isEnabled = false
        }

        binding.canvasBattleWriting.onStrokeCountChanged = { count ->
            val wordLen = currentQuestion?.targetTerm?.simplified?.trim()?.length ?: 1
            val slotIdx = viewModel.writingCharIndex.value.coerceIn(0, (wordLen - 1).coerceAtLeast(0))
            val prefix = if (wordLen > 1) "Char ${slotIdx + 1}/$wordLen · " else ""
            binding.tvWritingStatus.text = when {
                isModern && count > 0 -> "${prefix}$count strokes"
                isModern -> "${prefix}Draw Hanzi strokes below"
                count > 0 -> "🖌️ ${prefix}Strokes: $count · Tap Submit when ready"
                else -> "🖌️ ${prefix}Draw Hanzi strokes in the box below"
            }
            binding.btnWritingUndo.isEnabled = count > 0 && !isAnswerLocked
            binding.btnWritingClear.isEnabled = count > 0 && !isAnswerLocked
            binding.btnWritingSubmit.isEnabled = count > 0 && !isAnswerLocked
        }

        binding.btnWritingUndo.setOnClickListener {
            if (isAnswerLocked) return@setOnClickListener
            binding.canvasBattleWriting.undoLastStroke()
        }

        binding.btnWritingClear.setOnClickListener {
            if (isAnswerLocked) return@setOnClickListener
            binding.canvasBattleWriting.clearCanvas()
        }

        binding.btnWritingSubmit.setOnClickListener {
            if (isAnswerLocked) return@setOnClickListener
            val strokes = binding.canvasBattleWriting.getStrokeVectors()
            if (strokes.isEmpty()) {
                binding.tvWritingStatus.text = "⚠️ Draw at least 1 stroke before submitting"
                return@setOnClickListener
            }
            isAnswerLocked = true
            binding.canvasBattleWriting.isEnabled = false
            binding.btnWritingSubmit.isEnabled = false
            binding.btnWritingUndo.isEnabled = false
            binding.btnWritingClear.isEnabled = false

            val isDev = appContainer.engineSettingsManager.devModeUnlocked.value
            viewModel.submitWritingStrokes(strokes) { matched, hasMoreChars, charIdx, totalChars, recognizedHanzi, engineId, latencyMs ->
                val b = _binding ?: return@submitWritingStrokes
                val devSuffix = if (isDev) " ($engineId · ${latencyMs}ms)" else ""
                if (matched && hasMoreChars) {
                    appContainer.soundPlayer.play(Sfx.CORRECT)
                    isAnswerLocked = false
                    b.canvasBattleWriting.isEnabled = true
                    b.canvasBattleWriting.clearCanvas()
                    if (viewModel.isPinyinHintActive.value) {
                        val nextGuide = currentQuestion?.targetTerm?.simplified?.trim()
                            ?.getOrNull(charIdx)?.toString()
                        b.canvasBattleWriting.setGuideText(nextGuide)
                    }
                    b.btnWritingUndo.isEnabled = false
                    b.btnWritingClear.isEnabled = false
                    b.btnWritingSubmit.isEnabled = false
                    b.tvWritingStatus.text = "🖌️ Char ${charIdx + 1}/$totalChars · Draw next Hanzi"
                    b.tvSpeechFeedback.text =
                        "✅ '$recognizedHanzi' matched! Now draw char ${charIdx + 1}/$totalChars$devSuffix"
                } else if (matched) {
                    b.tvSpeechFeedback.text =
                        "✅ Matched $recognizedHanzi!$devSuffix"
                } else {
                    val targetWord = currentQuestion?.targetTerm
                    val expectedStr = targetWord?.simplified.orEmpty()
                    val detected = recognizedHanzi.ifBlank { "?" }
                    b.tvSpeechFeedback.text = if (targetWord != null) {
                        "❌ Detected '$detected' — Expected: $expectedStr (${targetWord.pinyin} · ${targetWord.english})"
                    } else {
                        "❌ Detected '$detected', expected '$expectedStr'"
                    }
                }
            }
        }

        binding.btnCantSpeak.setOnClickListener {
            stopSpeechCapture()
            viewModel.skipSpeakingFor15Minutes()
        }

        binding.btnSpeakMandarin.setOnClickListener {
            if (isAnswerLocked || isToneEvaluating) return@setOnClickListener
            val hasPermission = ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED

            if (hasPermission) {
                startSpeakingCapture()
            } else {
                audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    private fun openBattleInventoryPanel() {
        didDrinkInBagSession = false
        stopSpeechCapture()
        viewModel.pauseBattleTimers()
        binding.layoutBattleInventoryPanel.visibility = View.VISIBLE
        renderBattleInventoryItems(viewModel.ownedPotions.value)
    }

    private fun closeBattleInventoryPanel() {
        bagPotionAnimators.forEach { it.stop() }
        bagPotionAnimators.clear()
        if (_binding?.layoutBattleInventoryPanel?.visibility == View.VISIBLE) {
            binding.layoutBattleInventoryPanel.visibility = View.GONE
            if (!isLoadingOverlayActive) {
                viewModel.resumeBattleTimers()
            }
        }
    }

    private fun renderBattleInventoryItems(potions: List<OwnedPotion>) {
        val b = _binding ?: return
        bagPotionAnimators.forEach { it.stop() }
        bagPotionAnimators.clear()
        b.llBattleBagItems.removeAllViews()

        val density = resources.displayMetrics.density
        fun Int.dp(): Int = (this * density).toInt()

        val cardRaisedBg = requireContext().resolveAttrRes(R.attr.hqCardRaisedBg, R.drawable.bg_card_raised)
        if (potions.isEmpty()) {
            val emptyCard = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(cardRaisedBg)
                setPadding(16.dp(), 18.dp(), 16.dp(), 18.dp())
            }
            val emptyText = TextView(requireContext()).apply {
                text = "Your Battle Satchel has no Healing Potions!\nVisit the Crimson Cauldron Apothecary in the Merchant Shop to buy % Max HP potions."
                gravity = Gravity.CENTER
                textSize = 12f
                setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_text_muted))
            }
            emptyCard.addView(emptyText)
            b.llBattleBagItems.addView(emptyCard)
            return
        }
        potions.forEach { potion ->
            val card = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(cardRaisedBg)
                setPadding(10.dp(), 8.dp(), 10.dp(), 8.dp())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = 8.dp()
                }
            }

            val (drawableRes, cols) = when (potion.itemId) {
                "minor_healing_potion", "salve_elixir" -> R.drawable.potion_minor_red to 9
                "healing_potion", "vitality_elixir" -> R.drawable.potion_regular_red to 7
                "greater_healing_potion" -> R.drawable.potion_greater_red to 8
                "supreme_healing_potion" -> R.drawable.potion_supreme_red to 13
                else -> R.drawable.potion_minor_red to 9
            }

            val iconView = ImageView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(40.dp(), 40.dp())
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = potion.name
            }
            val anim = SpriteAnimator.startHorizontalStripAnimation(
                imageView = iconView,
                drawableRes = drawableRes,
                cols = cols,
                fps = 8,
                scaleFactor = 4,
            )
            bagPotionAnimators.add(anim)

            val infoCol = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = 10.dp()
                    marginEnd = 8.dp()
                }
            }

            val cleanTitle = potion.name.substringBefore(" (")
            val tvName = TextView(requireContext()).apply {
                text = cleanTitle
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_text_primary))
            }

            val tvMeta = TextView(requireContext()).apply {
                text = "+${potion.healPct}% Max HP · Owned: ${potion.quantity}x"
                textSize = 11f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_jade))
            }

            infoCol.addView(tvName)
            infoCol.addView(tvMeta)

            val drinkBtn = MaterialButton(requireContext()).apply {
                text = "Drink"
                textSize = 11f
                isAllCaps = false
                includeFontPadding = true
                insetTop = 0
                insetBottom = 0
                minHeight = 36.dp()
                minimumHeight = 36.dp()
                if (isModern) {
                    cornerRadius = 18.dp()
                }
                setPadding(12.dp(), 2.dp(), 12.dp(), 2.dp())
                setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_bg_deep))
                setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.hq_jade))
                setOnClickListener {
                    didDrinkInBagSession = true
                    appContainer.soundPlayer.play(Sfx.POTION)
                    viewModel.usePotionById(potion.itemId)
                }
            }

            card.addView(iconView)
            card.addView(infoCol)
            card.addView(drinkBtn)
            b.llBattleBagItems.addView(card)
        }
    }

    private fun startSpeakingCapture() {
        if (isToneEvaluating) return
        if (pcmAudioRecorder.isRecording) {
            binding.btnSpeakMandarin.isEnabled = false
            pcmAudioRecorder.stop()
            return
        }
        if (isSpeechRecognizerActive) {
            binding.btnSpeakMandarin.isEnabled = false
            binding.btnSpeakMandarin.text = "⏳ Checking..."
            runCatching { speechRecognizer?.stopListening() }
            return
        }
        if (viewModel.shouldUseToneNetForCurrentQuestion()) {
            startToneNetRecording()
        } else {
            startListeningWithSpeechRecognizer()
        }
    }

    private fun startToneNetRecording() {
        val question = currentQuestion ?: return
        stopSpeechCapture()
        viewModel.pauseTimerForSpeech()

        binding.tvSpeechNoiseWarning.visibility = View.GONE
        binding.btnSpeakMandarin.text = "🎙️ Starting mic..."
        binding.btnSpeakMandarin.isEnabled = false
        binding.tvSpeechFeedback.visibility = View.VISIBLE
        binding.tvSpeechFeedback.setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_gold))
        binding.tvSpeechFeedback.text =
            "🎙️ Speak '${question.targetTerm.simplified}' clearly now (ToneNet listening)..."

        pcmAudioRecorder.start(object : Pcm16kAudioRecorder.Listener {
            override fun onRecordingStarted() {
                val b = _binding ?: return
                b.btnSpeakMandarin.isEnabled = !isAnswerLocked && !isToneEvaluating
                b.btnSpeakMandarin.text = "⏹️ Tap to Stop (Listening...)"
            }

            override fun onAmplitude(rmsNormalized: Float) {
                val b = _binding ?: return
                if (isToneEvaluating || isAnswerLocked) return
                val bars = when {
                    rmsNormalized >= 0.45f -> "▂▄▆█"
                    rmsNormalized >= 0.22f -> "▂▄▆"
                    rmsNormalized >= 0.08f -> "▂▄"
                    else -> "▂"
                }
                b.btnSpeakMandarin.text = "⏹️ Tap to Stop ($bars)"
            }

            override fun onRecordingCompleted(samples: FloatArray) {
                val b = _binding ?: return
                isToneEvaluating = true
                b.btnSpeakMandarin.text = "⏳ Analyzing tones..."
                b.btnSpeakMandarin.isEnabled = false

                viewModel.submitToneAudio(
                    wav16k = samples,
                    onNoSpeechDetected = {
                        isToneEvaluating = false
                        val innerBinding = _binding ?: return@submitToneAudio
                        innerBinding.btnSpeakMandarin.text = "🎙️ Tap to Speak Mandarin"
                        innerBinding.btnSpeakMandarin.isEnabled = !isAnswerLocked
                        innerBinding.tvSpeechNoiseWarning.visibility = View.GONE
                        innerBinding.tvSpeechFeedback.visibility = View.VISIBLE
                        innerBinding.tvSpeechFeedback.setTextColor(
                            ContextCompat.getColor(requireContext(), R.color.hq_gold)
                        )
                        innerBinding.tvSpeechFeedback.text =
                            "⚠️ Mic didn't catch clear speech. Tap to try again or 'Can't Speak Now' to skip."
                    },
                    onFallbackRequired = {
                        isToneEvaluating = false
                        if (_binding != null && !isAnswerLocked) {
                            startListeningWithSpeechRecognizer()
                        }
                    },
                    onEvaluated = { eval ->
                        isToneEvaluating = false
                        isAnswerLocked = true
                        val innerBinding = _binding ?: return@submitToneAudio
                        innerBinding.btnSpeakMandarin.text = "🎙️ Tap to Speak Mandarin"
                        innerBinding.btnSpeakMandarin.isEnabled = false
                        innerBinding.tvSpeechFeedback.visibility = View.VISIBLE
                        innerBinding.tvSpeechFeedback.text = eval.feedback
                        val quality = eval.audioQuality
                        val showNoiseBanner = quality != null && !quality.warningMessage.isNullOrBlank() && (
                            quality.noiseLevel == AudioNoiseLevel.NOISY ||
                                (quality.noiseLevel == AudioNoiseLevel.MODERATE &&
                                    eval.grade != com.faldo.hsk_quest.engine.SpeechGrade.EXACT_MATCH)
                        )
                        if (showNoiseBanner) {
                            innerBinding.tvSpeechNoiseWarning.visibility = View.VISIBLE
                            innerBinding.tvSpeechNoiseWarning.text = quality.warningMessage
                        } else {
                            innerBinding.tvSpeechNoiseWarning.visibility = View.GONE
                        }
                    },
                )
            }

            override fun onRecordingError(message: String) {
                isToneEvaluating = false
                if (_binding != null && !isAnswerLocked) {
                    startListeningWithSpeechRecognizer()
                }
            }
        })
    }

    private fun startListeningWithSpeechRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(requireContext())) {
            showHqToast("Speech recognition unavailable on this device. Switched to Listening mode.")
            viewModel.disableSpeakingForBattle()
            return
        }

        stopSpeechRecognizer()
        viewModel.pauseTimerForSpeech()

        isSpeechRecognizerActive = true
        val isBossSentence = currentQuestion?.type?.isBossSpeaking == true
        binding.btnSpeakMandarin.text = "⏹️ Listening... (Tap to Stop)"
        binding.btnSpeakMandarin.isEnabled = true
        binding.tvSpeechNoiseWarning.visibility = View.GONE
        binding.tvSpeechFeedback.visibility = View.VISIBLE
        binding.tvSpeechFeedback.text = if (isBossSentence) {
            val reqWord = currentQuestion?.bossSpeakingPrompt?.requiredWord
                ?: currentQuestion?.targetTerm?.simplified.orEmpty()
            "🎙️ Speak 1 complete Mandarin sentence using '$reqWord', then tap Stop..."
        } else {
            "🎙️ Speak Mandarin clearly now..."
        }

        val recognizer = SpeechRecognizer.createSpeechRecognizer(requireContext())
        speechRecognizer = recognizer

        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                isSpeechRecognizerActive = false
                _binding?.btnSpeakMandarin?.apply {
                    text = if (isBossSentence) "⏳ Evaluating sentence..." else "⏳ Checking..."
                    isEnabled = false
                }
            }

            override fun onError(error: Int) {
                isSpeechRecognizerActive = false
                val b = _binding ?: return
                b.btnSpeakMandarin.text = if (isModern) "Tap to Speak" else "🎙️ Tap to Speak Mandarin"
                b.btnSpeakMandarin.isEnabled = !isAnswerLocked
                b.tvSpeechFeedback.text =
                    "⚠️ Mic didn't catch that. Tap 'Tap to Speak' to retry or 'Can't Speak Now' to skip."
                viewModel.resumeTimerAfterSpeech()
            }

            override fun onResults(results: Bundle?) {
                isSpeechRecognizerActive = false
                val b = _binding ?: return
                val matches = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    .orEmpty()
                if (currentQuestion?.type?.isBossSpeaking == true) {
                    b.btnSpeakMandarin.text = "⏳ Evaluating sentence..."
                    b.btnSpeakMandarin.isEnabled = false
                    viewModel.submitBossSentenceSpeech(matches) { eval ->
                        val inner = _binding ?: return@submitBossSentenceSpeech
                        isAnswerLocked = true
                        inner.btnSpeakMandarin.text = if (isModern) "Tap to Speak" else "🎙️ Tap to Speak Mandarin"
                        inner.btnSpeakMandarin.isEnabled = false
                        inner.tvSpeechFeedback.visibility = View.VISIBLE
                        inner.tvSpeechFeedback.text = eval.feedback
                    }
                    return
                }

                b.btnSpeakMandarin.text = if (isModern) "Tap to Speak" else "🎙️ Tap to Speak Mandarin"
                b.btnSpeakMandarin.isEnabled = !isAnswerLocked
                val eval = viewModel.submitSpeechResult(matches) ?: return
                isAnswerLocked = true
                b.tvSpeechFeedback.text = eval.feedback
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            if (isBossSentence) {
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1_800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1_400L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2_500L)
            }
        }
        runCatching {
            recognizer.startListening(intent)
        }.onFailure {
            isSpeechRecognizerActive = false
            binding.btnSpeakMandarin.text = "🎙️ Tap to Speak Mandarin"
            binding.btnSpeakMandarin.isEnabled = true
            viewModel.resumeTimerAfterSpeech()
        }
    }

    private fun stopSpeechCapture() {
        isToneEvaluating = false
        isSpeechRecognizerActive = false
        pcmAudioRecorder.cancel()
        stopSpeechRecognizer()
        _binding?.btnSpeakMandarin?.apply {
            text = "🎙️ Tap to Speak Mandarin"
            isEnabled = !isAnswerLocked
        }
    }

    private fun stopSpeechRecognizer() {
        isSpeechRecognizerActive = false
        runCatching {
            speechRecognizer?.stopListening()
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    private fun setupOptionButtons() {
        val optionButtons = listOf(
            binding.btnOption0,
            binding.btnOption1,
            binding.btnOption2,
            binding.btnOption3,
        )

        optionButtons.forEachIndexed { index, textView ->
            textView.setOnClickListener {
                handleOptionSelection(index, textView)
            }
        }
    }

    private fun handleOptionSelection(selectedIndex: Int, selectedView: TextView) {
        if (isAnswerLocked) return
        val q = currentQuestion ?: return
        if (q.type.isSpeaking || q.type.isWriting) return
        isAnswerLocked = true
        stopSpeechRecognizer()
        viewModel.submitAnswer(selectedIndex)
    }

    private var fleeDialog: androidx.appcompat.app.AlertDialog? = null

    private fun showFleeConfirmDialog() {
        val ctx = context ?: return
        if (fleeDialog?.isShowing == true) return
        viewModel.pauseBattleTimers()
        val dialog = ModernDialogHelper.createConfirmDialog(
            context = ctx,
            title = "Flee Battle?",
            message = "Are you sure you want to retreat? You will forfeit rewards but protect your coins and pet affection.",
            positiveText = "Flee",
            negativeText = "Keep Fighting",
            iconRes = R.drawable.ic_modern_retreat_crest,
            iconTintRes = R.color.modern_accent_ivory,
            isDestructive = false,
            cancelable = true,
            onPositive = {
                stopSpeechRecognizer()
                viewModel.flee()
            },
        )
        dialog.setOnDismissListener {
            if (fleeDialog === dialog) {
                fleeDialog = null
            }
            if (!isLoadingOverlayActive && viewModel.battleState.value?.isFinished == false) {
                viewModel.resumeBattleTimers()
            }
        }
        fleeDialog = dialog
        dialog.show()
    }

    private fun setupFleeButton() {
        binding.btnFlee.setOnClickListener {
            showFleeConfirmDialog()
        }

        // Ensure dialog is dismissed cleanly if the view is destroyed while open
        viewLifecycleOwner.lifecycle.addObserver(
            androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_DESTROY) {
                    fleeDialog?.dismiss()
                    fleeDialog = null
                }
            },
        )

        // Intercept system Back press so retreating submits damage/HP instead of resetting HP
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val b = _binding ?: return
                    if (b.layoutBattleInventoryPanel.visibility == View.VISIBLE) {
                        closeBattleInventoryPanel()
                        return
                    }
                    if (isLoadingOverlayActive || isShowingSubmissionOverlay || resultBottomSheet?.isShowing == true) {
                        return
                    }
                    showFleeConfirmDialog()
                }
            },
        )
    }

    private var isShowingSubmissionOverlay: Boolean = false

    private fun observeViewModel(areaId: Int, monsterTypeStr: String, monsterIndex: Int) {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.battleState.collect { state ->
                        state?.let {
                            renderBattleState(it)
                            maybeDismissInitialLoadingOverlay()
                        }
                    }
                }

                launch {
                    viewModel.currentQuestion.collect { question ->
                        question?.let {
                            if (lastRenderedQuestion !== it) {
                                lastRenderedQuestion = it
                                resetUiBeforeQuestion(it)
                                renderQuestion(it)
                            }
                            maybeDismissInitialLoadingOverlay()
                        }
                    }
                }

                launch {
                    viewModel.timerProgressMs.collect { remainingMs ->
                        renderTimer(remainingMs)
                    }
                }

                launch {
                    viewModel.nextQuestionDelay.collect { delayState ->
                        renderNextQuestionDelay(delayState)
                    }
                }

                launch {
                    viewModel.answerFeedback.collect { event ->
                        renderAnswerFeedback(event)
                    }
                }

                launch {
                    viewModel.activePet.collect { pet ->
                        renderActivePet(pet)
                    }
                }

                launch {
                    viewModel.elixirCount.collect { count ->
                        binding.btnQuickElixir.text = if (isModern) {
                            getString(R.string.battle_bag_fmt, count)
                        } else {
                            "🎒 ${getString(R.string.battle_bag_fmt, count)}"
                        }
                        binding.btnQuickElixir.alpha = if (count > 0) 1.0f else 0.75f
                    }
                }

                launch {
                    viewModel.ownedPotions.collect { potions ->
                        if (binding.layoutBattleInventoryPanel.visibility == View.VISIBLE) {
                            renderBattleInventoryItems(potions)
                            val state = viewModel.battleState.value
                            if (didDrinkInBagSession && (potions.isEmpty() || (state != null && state.playerHp >= state.playerMaxHp))) {
                                closeBattleInventoryPanel()
                            }
                        }
                    }
                }

                launch {
                    viewModel.battleToast.collect { msg ->
                        showHqToast(msg)
                    }
                }

                launch {
                    viewModel.isSubmittingResult.collect { submitting ->
                        renderSubmittingOverlay(submitting)
                    }
                }

                launch {
                    viewModel.activeQuestionEngine.collect {
                        binding.tvEngineBadge.visibility = View.GONE
                    }
                }

                launch {
                    appContainer.engineSettingsManager.devModeUnlocked.collect {
                        binding.tvEngineBadge.visibility = View.GONE
                    }
                }

                launch {
                    viewModel.serverResult.collect { result ->
                        renderSubmittingOverlay(false)
                        showResultBottomSheet(result, areaId, monsterTypeStr, monsterIndex)
                    }
                }
            }
        }
    }

    private fun resetUiBeforeQuestion(question: BattleQuestion) {
        val b = _binding ?: return
        isAnswerLocked = false
        stopSpeechCapture()
        TtsHelper.stopAll(tts)
        b.btnReplayAudio.text = if (isModern) getString(R.string.battle_listen) else "🔊 ${getString(R.string.battle_listen)}"
        b.layoutBossSceneBanner.visibility = View.GONE
        b.progressTimer.visibility = View.VISIBLE
        b.btnSkipDelay.visibility = View.GONE
        val accentColor = requireContext().resolveAttrColor(
            R.attr.hqAccentColor,
            ContextCompat.getColor(requireContext(), R.color.hq_gold),
        )
        b.progressTimer.setIndicatorColor(accentColor)
        b.tvSpeechFeedback.setTextColor(accentColor)
        b.tvSpeechFeedback.visibility = View.GONE
        b.tvSpeechNoiseWarning.visibility = View.GONE
        b.btnCantSpeak.isEnabled = true
        b.btnSkipListeningTts.visibility = View.GONE
        b.canvasBattleWriting.isEnabled = true
        b.btnWritingSubmit.isEnabled = false
        b.btnWritingUndo.isEnabled = false
        b.btnWritingClear.isEnabled = false

        val optionButtons = listOf(b.btnOption0, b.btnOption1, b.btnOption2, b.btnOption3)
        optionButtons.forEach { btn ->
            btn.maxLines = if (question.type.isBossListening) 3 else 2
            btn.isEnabled = true
            btn.alpha = 1f
        }
    }

    private fun renderAnswerFeedback(event: AnswerFeedbackEvent) {
        val b = _binding ?: return
        isAnswerLocked = true
        b.canvasBattleWriting.isEnabled = false
        b.btnSpeakMandarin.isEnabled = false
        b.btnCantSpeak.isEnabled = false
        b.btnWritingSubmit.isEnabled = false
        b.btnWritingUndo.isEnabled = false
        b.btnWritingClear.isEnabled = false
        b.btnShowPinyinHint.isEnabled = false
        b.btnSkipListeningTts.visibility = View.GONE

        appContainer.soundPlayer.play(if (event.isCorrect) Sfx.CORRECT else Sfx.WRONG)
        if (event.isCorrect) {
            HapticHelper.success(b.root, appContainer.engineSettingsManager)
        } else {
            HapticHelper.error(b.root, appContainer.engineSettingsManager)
        }

        val q = event.question
        val jade = ContextCompat.getColor(requireContext(), R.color.hq_jade)
        val crimson = ContextCompat.getColor(requireContext(), R.color.hq_crimson)
        val primary = ContextCompat.getColor(requireContext(), R.color.hq_text_primary)
        val muted = ContextCompat.getColor(requireContext(), R.color.hq_text_muted)

        val optionCorrectBg = requireContext().resolveAttrRes(R.attr.hqOptionCorrectBg, R.drawable.bg_option_correct)
        val optionWrongBg = requireContext().resolveAttrRes(R.attr.hqOptionWrongBg, R.drawable.bg_option_wrong)

        // Reveal the answer cue under the prompt (apply tone colors cleanly post-answer)
        val promptReveal = formatPromptAnswerReveal(q)
        if (!promptReveal.isNullOrBlank()) {
            b.tvPromptSub.setTextColor(muted)
            b.tvPromptSub.text = MandarinToneColorizer.colorizePinyin(
                promptReveal,
                enabled = appContainer.engineSettingsManager.toneColorsEnabled.value,
            )
        }

        if (!q.type.isSpeaking && !q.type.isWriting) {
            val optionButtons = listOf(b.btnOption0, b.btnOption1, b.btnOption2, b.btnOption3)
            optionButtons.forEachIndexed { idx, btn ->
                btn.isEnabled = false
                btn.maxLines = if (q.type.isBossListening) 3 else 2
                btn.alpha = 1f
                btn.text = formatOptionRevealText(q, idx)
                when {
                    idx == q.correctIndex -> {
                        btn.setBackgroundResource(optionCorrectBg)
                        btn.setTextColor(jade)
                    }
                    !event.isCorrect && idx == event.selectedIndex -> {
                        btn.setBackgroundResource(optionWrongBg)
                        btn.setTextColor(crimson)
                    }
                    else -> {
                        btn.setTextColor(primary)
                    }
                }
            }
            val story = q.bossListeningStory
            if (q.type.isBossListening && story != null) {
                val transcriptText = buildString {
                    story.lines.forEach { line ->
                        val prefix = if (line.speaker == "N") "" else "${line.speaker}: "
                        append(prefix).append(line.hanzi).append(" (").append(line.pinyin).append(")\n")
                    }
                    if (story.englishSummary.isNotBlank()) {
                        append(story.englishSummary)
                    }
                }.trim()
                b.tvSpeechFeedback.visibility = View.VISIBLE
                b.tvSpeechFeedback.text = transcriptText
                b.tvSpeechFeedback.setTextColor(if (event.isCorrect) jade else crimson)
            } else {
                b.tvSpeechFeedback.visibility = View.GONE
            }
        } else {
            val explanation = buildAnswerExplanation(event)
            b.tvSpeechFeedback.visibility = View.VISIBLE
            b.tvSpeechFeedback.text = explanation
            b.tvSpeechFeedback.setTextColor(if (event.isCorrect) jade else crimson)
        }
    }

    private fun formatPromptAnswerReveal(question: BattleQuestion): String? {
        val target = question.targetTerm
        return when (question.type) {
            QuestionType.HANZI_TO_PINYIN,
            QuestionType.HANZI_TO_ENGLISH,
            QuestionType.SPEAKING_CHALLENGE -> "Pinyin: ${target.pinyin}"
            QuestionType.BOSS_SPEAKING_SENTENCE -> {
                val p = question.bossSpeakingPrompt
                if (p != null) "Use: ${p.requiredWord} (${p.requiredPinyin}) · ${p.requiredMeaning}"
                else "Pinyin: ${target.pinyin}"
            }
            QuestionType.BOSS_LISTENING_COMPREHENSION ->
                question.bossListeningStory?.englishSummary?.takeIf { it.isNotBlank() }
                    ?: "Target Vocab: ${target.simplified} (${target.pinyin})"
            QuestionType.CLOZE_SENTENCE -> {
                val filled = question.pinyinHint?.replace("[ ___ ]", target.pinyin) ?: "Pinyin: ${target.pinyin}"
                val eng = question.clozeEnglishHint?.takeIf { it.isNotBlank() }
                if (eng != null) "$filled\n$eng" else filled
            }
            QuestionType.ENGLISH_TO_HANZI,
            QuestionType.WRITING_CHALLENGE,
            QuestionType.LISTENING_TO_ENGLISH,
            QuestionType.LISTENING_TO_HANZI -> "${target.simplified} • ${target.pinyin}"
        }
    }

    private fun formatOptionRevealText(question: BattleQuestion, index: Int): String {
        val raw = question.options.getOrNull(index).orEmpty()
        val term = question.optionTerms.getOrNull(index) ?: return raw
        return when (question.type) {
            QuestionType.ENGLISH_TO_HANZI,
            QuestionType.LISTENING_TO_HANZI,
            QuestionType.CLOZE_SENTENCE,
            QuestionType.HANZI_TO_PINYIN -> "${term.simplified} • ${term.pinyin}"
            else -> raw
        }
    }

    private fun buildAnswerExplanation(event: AnswerFeedbackEvent): String {
        event.customFeedback?.let { custom ->
            if (custom.isNotBlank()) return custom
        }
        val target = event.question.targetTerm
        val targetSummary = "${target.simplified} (${target.pinyin}) — ${conciseGloss(target.english, maxLen = 48)}"
        return when {
            event.isCorrect -> "✓ $targetSummary"
            event.isTimeout -> "⏰ Time's up! Answer: $targetSummary"
            else -> {
                val chosen = event.question.optionTerms.getOrNull(event.selectedIndex)
                if (chosen != null && chosen.simplified != target.simplified) {
                    "✕ ${chosen.simplified} (${chosen.pinyin}) = ${conciseGloss(chosen.english, maxLen = 28)} · ✓ $targetSummary"
                } else {
                    "✕ Correct: $targetSummary"
                }
            }
        }
    }

    private fun conciseGloss(english: String, maxLen: Int = 34): String {
        val primary = english.split(";", "/").firstOrNull()?.trim().orEmpty().ifBlank { english.trim() }
        return if (primary.length > maxLen) "${primary.take(maxLen - 1)}…" else primary
    }

    private fun renderNextQuestionDelay(delayState: NextQuestionDelayState?) {
        val b = _binding ?: return
        if (delayState == null || delayState.totalMs <= 0L) {
            b.btnSkipDelay.visibility = View.GONE
            return
        }
        val color = ContextCompat.getColor(
            requireContext(),
            if (delayState.isCorrect) R.color.hq_jade else R.color.hq_crimson,
        )
        b.progressTimer.visibility = View.VISIBLE
        b.btnSkipDelay.visibility = View.VISIBLE
        b.btnSkipDelay.text = if (delayState.isBattleEnding) "Finish ›" else "Next ›"
        b.progressTimer.setIndicatorColor(color)
        b.progressTimer.progress =
            ((delayState.remainingMs.toFloat() / delayState.totalMs) * 1000f).toInt().coerceIn(0, 1000)
    }

    private fun renderSubmittingOverlay(submitting: Boolean) {
        val b = _binding ?: return
        if (submitting) {
            isShowingSubmissionOverlay = true
            isLoadingOverlayActive = true
            b.btnSkipDelay.visibility = View.GONE
            loadingDismissRunnable?.let { b.layoutBattleLoading.removeCallbacks(it) }
            val phase = viewModel.battleState.value?.phase
            b.tvLoadingStageTitle.text = when (phase) {
                BattleState.Phase.FLED -> "🏃 Retreating Safely..."
                BattleState.Phase.VICTORY -> "🏆 Recording Victory..."
                BattleState.Phase.DEFEAT -> "💀 Recording Battle Result..."
                else -> "⚔️ Syncing Battle Result..."
            }
            b.tvBattleTip.text = "Syncing XP, Coins & Vocab Mastery..."
            b.tvLoadingTapHint.visibility = View.GONE
            b.layoutBattleLoading.setBackgroundColor(
                if (isModern) Color.argb(242, 8, 9, 13) else Color.argb(215, 14, 14, 18)
            )
            b.layoutBattleLoading.alpha = 1f
            b.layoutBattleLoading.visibility = View.VISIBLE
            b.layoutBattleLoading.setOnClickListener { }
            applyBattleArenaBlur(enabled = true)
        } else if (isShowingSubmissionOverlay) {
            isShowingSubmissionOverlay = false
            isLoadingOverlayActive = false
            b.layoutBattleLoading.visibility = View.GONE
            applyBattleArenaBlur(enabled = false)
        }
    }

    private fun renderActivePet(pet: PetItem?) {
        val b = _binding ?: return
        petAttackResetRunnable?.let { b.ivBattlePetSprite.removeCallbacks(it) }
        petAttackResetRunnable = null
        petSpriteAnimator?.stop()
        petSpriteAnimator = null

        b.layoutBattlePetBox.visibility = View.VISIBLE
        if (pet == null) {
            val fallbackDrawable = SpriteAnimator.resolvePetDrawable(
                requireContext(),
                "wood_rat",
                "pet_wood_rat",
            )
            petSpriteAnimator = SpriteAnimator.startAnimation(
                imageView = b.ivBattlePetSprite,
                drawableRes = fallbackDrawable,
                rows = 3,
                cols = 4,
                targetRow = 0,
                frameCount = 4,
                fps = 6,
            )
            b.tvBattlePetName.text = "Spirit Beast"
            b.tvBattlePetBuff.text = if (isModern) "Ready" else "🐾 Ready"
            b.ivPetShieldVfx.alpha = 0f
            return
        }

        val petDrawable = SpriteAnimator.resolvePetDrawable(
            requireContext(),
            pet.petType,
            pet.spriteKey,
        )
        petSpriteAnimator = SpriteAnimator.startAnimation(
            imageView = b.ivBattlePetSprite,
            drawableRes = petDrawable,
            rows = 3,
            cols = 4,
            targetRow = if (pet.isSleeping) 2 else 0,
            frameCount = 4,
            fps = if (pet.isSleeping) 4 else 6,
        )

        b.tvBattlePetName.text = UiLocaleMapper.petSpeciesName(
            requireContext(),
            pet.petType,
            pet.name.substringBefore(" (").ifBlank { pet.name },
        )
        val spec = PetBuffCatalog.resolveSpec(pet)
        val shortBadge = UiLocaleMapper.petBuffShortBadge(requireContext(), pet.petType, pet.buffType)
        b.tvBattlePetBuff.text = when {
            pet.isSleeping && isModern -> "Asleep"
            pet.isSleeping -> "💤 Asleep"
            isModern -> shortBadge
            else -> "✦ $shortBadge"
        }

        val shieldsLeft = viewModel.battleState.value?.shieldsRemaining ?: spec.shieldCharges
        val shieldReady = !pet.isSleeping && spec.shieldCharges > 0 && shieldsLeft > 0
        b.ivPetShieldVfx.alpha = if (shieldReady) 0.28f else 0f
    }

    private fun renderBattleState(state: BattleState) {
        // Sync Modern ambient glow with realm / enraged boss state
        appContainer.ambientMoodStore.updateForBattle(state.monster.areaId, state.isBossEnraged)

        // Monster sprite, HP & Boss Enrage indicator
        setupMonsterVisuals(
            areaId = state.monster.areaId,
            monsterTypeStr = state.monster.type.apiName,
            preferredSpriteKey = state.monster.spriteKey,
        )
        binding.tvMonsterName.text = state.monster.name
        binding.tvMonsterHpNumeric.text = "${DamageCalculator.formatDecimal(state.monsterHp)}/${state.monster.maxHp}"
        binding.progressMonsterHp.progress = state.monsterHpPercent
        binding.tvBossEnrage.visibility = if (state.isBossEnraged) View.VISIBLE else View.GONE
        binding.tvMonsterRoleTag.text = when (state.monster.type.apiName.lowercase()) {
            "boss" -> if (isModern) "Gatekeeper" else "👑 Gatekeeper Boss"
            "elite" -> if (isModern) "Elite" else "⚔️ Elite Guardian"
            else -> if (isModern) "Encounter" else "👹 Realm Fiend"
        }

        // Update ambient shield aura when shield is active and not mid-burst
        if (!state.wasShieldBlocked) {
            binding.ivPetShieldVfx.alpha = if (state.shieldAvailable) 0.28f else 0f
        }

        // Player HP & Buff label
        val hpFormatted = "${DamageCalculator.formatDecimal(state.playerHp)}/${state.playerMaxHp}"
        binding.tvPlayerHpNumeric.text = if (isModern) {
            "$hpFormatted (${state.playerHpPercent}%)"
        } else {
            "❤️ $hpFormatted (${state.playerHpPercent}%)"
        }
        binding.progressPlayerHp.progress = state.playerHpPercent

        val hpColorRes = when {
            state.playerHpPercent > 50 -> R.color.hq_jade
            state.playerHpPercent > 25 -> R.color.hq_gold
            else -> R.color.hq_crimson
        }
        val hpColor = ContextCompat.getColor(requireContext(), hpColorRes)
        binding.progressPlayerHp.setIndicatorColor(hpColor)
        binding.tvPlayerHpNumeric.setTextColor(hpColor)

        binding.btnFlee.isEnabled = !state.isFinished
        binding.btnQuickElixir.isEnabled = !state.isFinished
        if (state.isFinished) {
            closeBattleInventoryPanel()
        }

        if (!state.activeBuffLabel.isNullOrBlank()) {
            binding.tvPlayerLabel.text = state.activeBuffLabel
        } else {
            binding.tvPlayerLabel.text = if (isModern) getString(R.string.battle_vitality) else "🛡️ ${getString(R.string.battle_vitality)}"
        }

        if (didDrinkInBagSession &&
            binding.layoutBattleInventoryPanel.visibility == View.VISIBLE &&
            state.playerHp >= state.playerMaxHp.toDouble()
        ) {
            closeBattleInventoryPanel()
        }

        // Warning banner for Underleveled Gatekeeper Boss
        if (state.isGatekeeperPenaltyActive) {
            binding.tvStageLabel.setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_crimson))
        }

        // Combo indicator
        if (state.combo > 1) {
            binding.tvCombo.visibility = View.VISIBLE
            binding.tvCombo.text = if (isModern) "${state.combo}×" else "${state.combo} COMBO"
        } else {
            binding.tvCombo.visibility = View.INVISIBLE
        }

        val currentPet = viewModel.activePet.value
        val currentPetSpec = currentPet?.let { PetBuffCatalog.resolveSpec(it) }
        val hasShieldAura = currentPet != null &&
            !currentPet.isSleeping &&
            (currentPetSpec?.shieldCharges ?: 0) > 0 &&
            state.shieldsRemaining > 0
        binding.ivPetShieldVfx.alpha = if (hasShieldAura) 0.28f else 0f

        // Pokémon-style Duel Turn Animations: only run once per unique turn/state snapshot
        val turnKey = "${state.questionIndex}:${state.totalDamageDealt}:${state.totalDamageTaken}:${state.shieldsRemaining}:${state.totalPetHealing}:${state.lastRebirthTriggered}"
        if (turnKey != lastAnimatedTurnKey) {
            lastAnimatedTurnKey = turnKey
            if (state.lastDamageDealt > 0.0) {
                appContainer.soundPlayer.play(if (state.wasCritical) Sfx.CRIT else Sfx.HIT)
                triggerPetAttackLunge(state.wasCritical)
                triggerDamagePopup(state.lastDamageDealt, state.wasCritical)
                triggerMonsterHitAndSlash(state.wasCritical)
            }
            if (state.wasShieldBlocked) {
                appContainer.soundPlayer.play(Sfx.CORRECT)
                triggerMonsterCounterAndPetShieldBlock()
            } else if (state.lastDamageTaken > 0.0) {
                triggerMonsterCounterAndPetHit(state.lastDamageTaken)
                triggerPlayerDamageShake()
            }
            if (state.lastRebirthTriggered) {
                binding.tvPetDamagePopup.animate().cancel()
                binding.tvPetDamagePopup.text = "🔥 PHOENIX REVIVE!"
                binding.tvPetDamagePopup.setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_gold))
                binding.tvPetDamagePopup.alpha = 1f
                binding.tvPetDamagePopup.translationY = 0f
                binding.tvPetDamagePopup.animate().alpha(0f).translationY(-32f).setDuration(1100L).start()
            } else if (state.lastPetHeal > 0.0 && state.lastDamageTaken == 0.0 && !state.wasShieldBlocked) {
                binding.tvPetDamagePopup.animate().cancel()
                binding.tvPetDamagePopup.text = "+${DamageCalculator.formatDecimal(state.lastPetHeal)} HP 💚"
                binding.tvPetDamagePopup.setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_jade))
                binding.tvPetDamagePopup.alpha = 1f
                binding.tvPetDamagePopup.translationY = 0f
                binding.tvPetDamagePopup.animate().alpha(0f).translationY(-26f).setDuration(900L).start()
            }
        }

        // Low HP Warning Dialog (< 20% HP)
        if (state.isLowHpWarningActive && (lowHpDialog == null || !lowHpDialog!!.isShowing)) {
            showLowHpWarningDialog()
        }
    }

    private fun renderQuestion(question: BattleQuestion) {
        stopSpeechRecognizer()
        currentQuestion = question
        isAnswerLocked = false
        if (isLoadingOverlayActive || binding.layoutBattleInventoryPanel.visibility == View.VISIBLE) {
            viewModel.pauseTimerForSpeech()
        }

        binding.tvQuestionType.text = question.type.displayLabel.uppercase()
        val toneEnabled = appContainer.engineSettingsManager.toneColorsEnabled.value
        val canColorizePrompt = toneEnabled &&
            question.type == QuestionType.HANZI_TO_ENGLISH &&
            question.prompt == question.targetTerm.simplified
        binding.tvPromptPrimary.text = if (canColorizePrompt) {
            MandarinToneColorizer.colorizeHanzi(
                hanzi = question.prompt,
                pinyin = question.targetTerm.pinyin,
                enabled = true,
            )
        } else {
            question.prompt
        }
        if (isModern) {
            val trimmedPrompt = question.prompt.trim()
            val hasLatin = trimmedPrompt.any { it in 'a'..'z' || it in 'A'..'Z' }
            val opticalSp = when {
                !hasLatin && trimmedPrompt.length <= 2 -> 34f
                !hasLatin && trimmedPrompt.length <= 4 -> 28f
                trimmedPrompt.length <= 14 -> 22f
                trimmedPrompt.length <= 28 -> 19f
                else -> 17f
            }
            binding.tvPromptPrimary.setTextSize(TypedValue.COMPLEX_UNIT_SP, opticalSp)
        }
        binding.tvPromptSub.text = question.subPrompt.orEmpty()
        binding.tvPromptSub.setTextColor(
            ContextCompat.getColor(requireContext(), R.color.hq_text_muted)
        )

        // Reset per-question Pinyin/Trace hint button (-50% DMG for 1 question)
        if (!question.pinyinHint.isNullOrBlank()) {
            binding.btnShowPinyinHint.visibility = View.VISIBLE
            binding.btnShowPinyinHint.text = when {
                isModern && question.type.isWriting -> "Trace (-50%)"
                isModern -> "Pinyin (-50%)"
                question.type.isWriting -> "💡 Show Trace (-50% DMG)"
                else -> "💡 Show Pinyin (-50% DMG)"
            }
            binding.btnShowPinyinHint.isEnabled = true
        } else {
            binding.btnShowPinyinHint.visibility = View.GONE
        }

        binding.btnReplayAudio.visibility =
            if (question.type.isListening) View.VISIBLE else View.GONE
        binding.btnSkipListeningTts.visibility =
            if (question.type.isListening && !isChineseTtsSupported) View.VISIBLE else View.GONE
        binding.tvSpeechFeedback.visibility =
            if (question.type.isSpeaking || question.type.isWriting) View.VISIBLE else View.GONE

        val optionViews = listOf(
            binding.btnOption0,
            binding.btnOption1,
            binding.btnOption2,
            binding.btnOption3,
        )

        val bossPrompt = question.bossSpeakingPrompt
        if (question.type.isBossSpeaking && bossPrompt != null) {
            binding.layoutBossSceneBanner.visibility = View.VISIBLE
            val sceneRes = resources.getIdentifier(
                bossPrompt.sceneKey,
                "drawable",
                requireContext().packageName,
            ).takeIf { it != 0 } ?: R.drawable.ic_scene_book
            binding.ivPromptScene.setImageResource(sceneRes)
            binding.tvRequiredWordChip.text = "Must use: ${bossPrompt.requiredWord}"
        } else {
            binding.layoutBossSceneBanner.visibility = View.GONE
        }

        if (question.type.isSpeaking) {
            optionViews.forEach { it.visibility = View.GONE }
            binding.layoutWritingActions.visibility = View.GONE
            binding.canvasBattleWriting.setGuideText(null)
            binding.canvasBattleWriting.clearCanvas()
            binding.layoutSpeakingActions.visibility = View.VISIBLE
            binding.btnSpeakMandarin.text = if (isModern) "Tap to Speak" else "🎙️ Tap to Speak Mandarin"
            binding.btnSpeakMandarin.isEnabled = true
            binding.tvSpeechFeedback.visibility = View.VISIBLE
            binding.tvSpeechFeedback.text = when {
                question.type.isBossSpeaking && bossPrompt != null ->
                    "🎙️ Speak 1 complete Mandarin sentence using '${bossPrompt.requiredWord}' (min ${bossPrompt.minChars} chars)"
                isModern -> "Tap below and pronounce ${question.targetTerm.simplified} clearly"
                viewModel.shouldUseToneNetForCurrentQuestion() ->
                    "🎙️ Tap 'Tap to Speak Mandarin' and pronounce ${question.targetTerm.simplified} with clear tones"
                else -> "🎙️ Tap 'Tap to Speak Mandarin' below and pronounce ${question.targetTerm.simplified} aloud"
            }
        } else if (question.type.isWriting) {
            optionViews.forEach { it.visibility = View.GONE }
            binding.layoutSpeakingActions.visibility = View.GONE
            binding.layoutWritingActions.visibility = View.VISIBLE
            binding.canvasBattleWriting.isEnabled = true
            binding.canvasBattleWriting.setGuideText(null)
            binding.canvasBattleWriting.clearCanvas()
            val totalChars = question.targetTerm.simplified.trim().length.coerceAtLeast(1)
            val prefix = if (totalChars > 1) "Char 1/$totalChars · " else ""
            binding.tvWritingStatus.text = if (isModern) {
                "${prefix}Draw Hanzi strokes below"
            } else {
                "🖌️ ${prefix}Draw Hanzi strokes in the box below"
            }
            binding.btnWritingUndo.isEnabled = false
            binding.btnWritingClear.isEnabled = false
            binding.btnWritingSubmit.isEnabled = false
            binding.tvSpeechFeedback.text = if (totalChars > 1) {
                "Word has $totalChars characters — draw Char 1/$totalChars cleanly, then tap Submit"
            } else {
                "Draw the character cleanly, then tap Submit"
            }
        } else {
            binding.layoutSpeakingActions.visibility = View.GONE
            binding.layoutWritingActions.visibility = View.GONE
            binding.canvasBattleWriting.setGuideText(null)
            binding.canvasBattleWriting.clearCanvas()
            val story = question.bossListeningStory
            if (question.type.isBossListening && story != null) {
                if (!isLoadingOverlayActive && appContainer.engineSettingsManager.autoPlayListening.value) {
                    playBossListeningDialogue(story)
                }
            } else if (question.type.isListening && appContainer.engineSettingsManager.autoPlayListening.value) {
                speakMandarin(question.targetTerm.simplified)
            }
            val optionIdleBg = requireContext().resolveAttrRes(R.attr.hqOptionIdleBg, R.drawable.bg_option_idle)
            optionViews.forEachIndexed { i, view ->
                view.visibility = View.VISIBLE
                view.maxLines = if (question.type.isBossListening) 3 else 2
                view.setBackgroundResource(optionIdleBg)
                view.setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_text_primary))
                view.text = question.options.getOrElse(i) { "" }
                view.alpha = 1f
                view.isEnabled = true
            }
        }
        animateQuestionStageEntry()
    }

    private fun renderTimer(remainingMs: Long) {
        if (viewModel.nextQuestionDelay.value != null) return
        val limitMs = viewModel.currentQuestionLimitMs.value.coerceAtLeast(1L)
        val progress = ((remainingMs * 1000L) / limitMs).toInt().coerceIn(0, 1000)
        binding.progressTimer.progress = progress
        binding.progressTimer.setIndicatorColor(
            requireContext().resolveAttrColor(
                R.attr.hqAccentColor,
                ContextCompat.getColor(requireContext(), R.color.hq_gold),
            )
        )
    }

    private fun animateQuestionStageEntry() {
        if (!isModern || appContainer.engineSettingsManager.reducedMotionEnabled.value) return
        val stage = binding.cardQuestion
        stage.animate().cancel()
        stage.alpha = 0.25f
        stage.translationY = 10f * resources.displayMetrics.density
        stage.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(220L)
            .start()
    }

    private fun triggerPetAttackLunge(isCrit: Boolean) {
        val b = _binding ?: return
        val pet = viewModel.activePet.value

        // Switch awake pet to Row 1 (Attack / Happy pose) during the lunge
        if (pet == null || !pet.isSleeping) {
            val petDrawable = SpriteAnimator.resolvePetDrawable(
                requireContext(),
                pet?.petType ?: "wood_rat",
                pet?.spriteKey ?: "pet_wood_rat",
            )
            petAttackResetRunnable?.let { b.ivBattlePetSprite.removeCallbacks(it) }
            petSpriteAnimator?.stop()
            petSpriteAnimator = SpriteAnimator.startAnimation(
                imageView = b.ivBattlePetSprite,
                drawableRes = petDrawable,
                rows = 3,
                cols = 4,
                targetRow = 1,
                frameCount = 4,
                fps = 10,
            )

            val resetRun = Runnable {
                val curBinding = _binding ?: return@Runnable
                val curPet = viewModel.activePet.value
                petSpriteAnimator?.stop()
                petSpriteAnimator = SpriteAnimator.startAnimation(
                    imageView = curBinding.ivBattlePetSprite,
                    drawableRes = SpriteAnimator.resolvePetDrawable(
                        curBinding.root.context,
                        curPet?.petType ?: "wood_rat",
                        curPet?.spriteKey ?: "pet_wood_rat",
                    ),
                    rows = 3,
                    cols = 4,
                    targetRow = if (curPet?.isSleeping == true) 2 else 0,
                    frameCount = 4,
                    fps = if (curPet?.isSleeping == true) 4 else 6,
                )
            }
            petAttackResetRunnable = resetRun
            b.ivBattlePetSprite.postDelayed(resetRun, 550L)
        }

        // Lunge pet right across the arena toward the monster
        val lungeDistance = if (isCrit) 46f else 36f
        val pvhX = PropertyValuesHolder.ofFloat(View.TRANSLATION_X, 0f, lungeDistance, -6f, 0f)
        val pvhY = PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 0f, -12f, 0f)
        val pvhScaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, if (isCrit) 1.2f else 1.12f, 1f)
        val pvhScaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, if (isCrit) 1.2f else 1.12f, 1f)
        ObjectAnimator.ofPropertyValuesHolder(
            b.ivBattlePetSprite,
            pvhX,
            pvhY,
            pvhScaleX,
            pvhScaleY,
        ).apply {
            duration = 360
            interpolator = OvershootInterpolator(1.1f)
            start()
        }
    }

    private fun triggerMonsterCounterAndPetShieldBlock() {
        val b = _binding ?: return

        // Monster lunges left toward the frontline pet
        ObjectAnimator.ofFloat(
            b.ivMonsterSprite,
            View.TRANSLATION_X,
            0f, -38f, 6f, 0f,
        ).apply {
            duration = 340
            start()
        }

        // Pet shield aura flares brightly and absorbs the blow
        b.ivPetShieldVfx.apply {
            alpha = 1f
            scaleX = 0.65f
            scaleY = 0.65f
        }
        val pvhScaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.65f, 1.3f, 1.0f)
        val pvhScaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.65f, 1.3f, 1.0f)
        val pvhAlpha = PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0.9f, 0f)
        ObjectAnimator.ofPropertyValuesHolder(
            b.ivPetShieldVfx,
            pvhScaleX,
            pvhScaleY,
            pvhAlpha,
        ).apply {
            duration = 620
            start()
        }

        // Floating "🛡️ BLOCKED!" popup above the pet
        b.tvPetDamagePopup.text = "🛡️ BLOCKED!"
        b.tvPetDamagePopup.setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_gold))
        b.tvPetDamagePopup.alpha = 1f
        b.tvPetDamagePopup.translationY = 0f
        ObjectAnimator.ofPropertyValuesHolder(
            b.tvPetDamagePopup,
            PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 0f, -64f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0f),
        ).apply {
            duration = 750
            interpolator = OvershootInterpolator(1.2f)
            start()
        }
    }

    private fun triggerMonsterCounterAndPetHit(damageTaken: Double) {
        val b = _binding ?: return
        val reducedMotion = appContainer.engineSettingsManager.reducedMotionEnabled.value

        if (!reducedMotion) {
            // Monster lunges left toward the frontline pet
            ObjectAnimator.ofFloat(
                b.ivMonsterSprite,
                View.TRANSLATION_X,
                0f, -38f, 6f, 0f,
            ).apply {
                duration = 340
                start()
            }

            // Frontline pet shakes on impact
            ObjectAnimator.ofFloat(
                b.ivBattlePetSprite,
                View.TRANSLATION_X,
                0f, -16f, 16f, -12f, 12f, -6f, 6f, 0f,
            ).apply {
                duration = 380
                start()
            }
        }
        b.ivBattlePetSprite.setColorFilter(Color.argb(140, 255, 50, 50))
        b.ivBattlePetSprite.postDelayed({
            _binding?.ivBattlePetSprite?.clearColorFilter()
        }, 190)

        // Floating "-X HP" popup above the pet
        b.tvPetDamagePopup.text = "-${DamageCalculator.formatDecimal(damageTaken)} HP"
        b.tvPetDamagePopup.setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_crimson))
        b.tvPetDamagePopup.alpha = 1f
        b.tvPetDamagePopup.translationY = 0f
        ObjectAnimator.ofPropertyValuesHolder(
            b.tvPetDamagePopup,
            PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 0f, -64f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0f),
        ).apply {
            duration = 750
            interpolator = OvershootInterpolator(1.2f)
            start()
        }
    }

    private fun triggerMonsterHitAndSlash(isCrit: Boolean) {
        if (!appContainer.engineSettingsManager.reducedMotionEnabled.value) {
            ObjectAnimator.ofFloat(
                binding.ivMonsterSprite,
                View.TRANSLATION_X,
                0f, -18f, 18f, -14f, 14f, -8f, 8f, 0f,
            ).apply {
                duration = 380
                start()
            }
        }

        binding.ivMonsterSprite.setColorFilter(Color.argb(140, 255, 50, 50))
        binding.ivMonsterSprite.postDelayed({
            _binding?.ivMonsterSprite?.clearColorFilter()
        }, 180)

        binding.ivSlashVfx.apply {
            setImageResource(if (isCrit) R.drawable.ic_vfx_crit_burst else R.drawable.ic_vfx_slash)
            alpha = 1f
            scaleX = 0.35f
            scaleY = 0.35f
            rotation = -20f
        }
        val pvhScaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 0.35f, 1.25f)
        val pvhScaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.35f, 1.25f)
        val pvhRot = PropertyValuesHolder.ofFloat(View.ROTATION, -20f, 15f)
        val pvhAlpha = PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0f)
        ObjectAnimator.ofPropertyValuesHolder(
            binding.ivSlashVfx,
            pvhScaleX,
            pvhScaleY,
            pvhRot,
            pvhAlpha,
        ).apply {
            duration = 360
            start()
        }
    }

    private fun triggerDamagePopup(damage: Double, isCrit: Boolean) {
        binding.tvDamagePopup.text = "-${DamageCalculator.formatDecimal(damage)}${if (isCrit) " CRIT!" else ""}"
        binding.tvDamagePopup.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (isCrit) R.color.hq_gold else R.color.hq_crimson
            )
        )
        binding.tvDamagePopup.alpha = 1f
        binding.tvDamagePopup.translationY = 0f

        val pvhY = PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 0f, -80f)
        val pvhAlpha = PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0f)

        ObjectAnimator.ofPropertyValuesHolder(binding.tvDamagePopup, pvhY, pvhAlpha).apply {
            duration = 750
            interpolator = OvershootInterpolator(1.2f)
            start()
        }
    }

    private fun triggerPlayerDamageShake() {
        if (appContainer.engineSettingsManager.reducedMotionEnabled.value) return
        val shake = ObjectAnimator.ofFloat(
            binding.cardPlayerStatus,
            View.TRANSLATION_X,
            0f, -12f, 12f, -8f, 8f, -4f, 4f, 0f
        )
        shake.duration = 400
        shake.start()
    }

    private fun showLowHpWarningDialog() {
        viewModel.pauseBattleTimers()
        val dialog = ModernDialogHelper.createConfirmDialog(
            context = requireContext(),
            title = if (isModern) getString(R.string.battle_low_hp_title) else "⚠️ ${getString(R.string.battle_low_hp_title)}!",
            message = getString(R.string.battle_low_hp_msg),
            positiveText = getString(R.string.battle_flee_confirm_btn),
            negativeText = getString(R.string.battle_fight_on_risk),
            iconRes = R.drawable.ic_modern_heart_glow,
            iconTintRes = R.color.modern_crimson,
            isDestructive = true,
            cancelable = false,
            onPositive = {
                stopSpeechRecognizer()
                viewModel.flee()
            },
            onNegative = {
                viewModel.dismissLowHpWarning()
            },
        )
        dialog.setOnDismissListener {
            if (lowHpDialog === dialog) {
                lowHpDialog = null
            }
            if (!isLoadingOverlayActive && viewModel.battleState.value?.isFinished == false) {
                viewModel.resumeBattleTimers()
            }
        }
        lowHpDialog = dialog
        dialog.show()
    }

    private fun showResultBottomSheet(
        result: BattleResultResponse,
        areaId: Int,
        monsterTypeStr: String,
        monsterIndex: Int,
    ) {
        stopSpeechRecognizer()
        resultBottomSheet?.dismiss()

        val sheet = BottomSheetDialog(requireContext())
        sheet.applyModernSheetChrome()
        val sheetRoot = layoutInflater.inflate(
            if (isModern) R.layout.sheet_battle_result_modern else R.layout.sheet_battle_result,
            null,
            false,
        )
        val sheetBinding = SheetBattleResultBinding.bind(sheetRoot)
        sheet.setContentView(sheetBinding.root)
        sheet.setCancelable(false)
        val settings = appContainer.engineSettingsManager
        sheetBinding.btnFightAgain.attachSpringPress(settings)
        sheetBinding.btnReturnWorldMap.attachSpringPress(settings)

        val ivCrest = sheetRoot.findViewById<ImageView>(R.id.iv_result_crest)
        when (result.result) {
            "win" -> {
                if (isModern) {
                    ivCrest?.setImageResource(R.drawable.ic_modern_trophy_crest)
                    ivCrest?.imageTintList = null
                    sheetBinding.tvResultTitle.text = getString(R.string.battle_result_victory)
                    sheetBinding.tvResultTitle.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.modern_accent_ivory)
                    )
                } else {
                    sheetBinding.tvResultIcon.text = "🏆"
                    sheetBinding.tvResultTitle.text = "VICTORY!"
                    sheetBinding.tvResultTitle.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.hq_gold)
                    )
                }
            }
            "lose" -> {
                if (isModern) {
                    ivCrest?.setImageResource(R.drawable.ic_modern_defeat_crest)
                    ivCrest?.imageTintList = null
                    sheetBinding.tvResultTitle.text = getString(R.string.battle_result_defeat)
                    sheetBinding.tvResultTitle.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.modern_crimson)
                    )
                } else {
                    sheetBinding.tvResultIcon.text = "💀"
                    sheetBinding.tvResultTitle.text = "DEFEATED"
                    sheetBinding.tvResultTitle.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.hq_crimson)
                    )
                }
            }
            else -> {
                if (isModern) {
                    ivCrest?.setImageResource(R.drawable.ic_modern_retreat_crest)
                    ivCrest?.imageTintList = null
                    sheetBinding.tvResultTitle.text = getString(R.string.battle_result_retreat)
                    sheetBinding.tvResultTitle.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.modern_text_primary)
                    )
                } else {
                    sheetBinding.tvResultIcon.text = "🏃"
                    sheetBinding.tvResultTitle.text = "TACTICAL RETREAT"
                    sheetBinding.tvResultTitle.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.hq_text_muted)
                    )
                }
            }
        }

        if (result.levelUp) {
            appContainer.soundPlayer.play(Sfx.LEVEL_UP)
        } else if (result.result == "win") {
            appContainer.soundPlayer.play(Sfx.MONSTER_DEFEAT)
        }

        sheetBinding.tvResultMessage.text = result.message
        sheetBinding.tvXpReward.text = if (result.xpEarned > 0) "+${result.xpEarned}" else "${result.xpEarned}"
        sheetBinding.tvCoinsReward.text = when {
            result.coinsEarned > 0 -> "+${result.coinsEarned}"
            result.result == "lose" -> "-10%"
            else -> "0"
        }
        sheetBinding.tvCoinsReward.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                when {
                    result.result == "lose" && isModern -> R.color.modern_crimson
                    result.result == "lose" -> R.color.hq_crimson
                    isModern -> R.color.modern_accent_ivory
                    else -> R.color.hq_gold
                },
            )
        )
        sheetBinding.tvDamageDealtStat.text = DamageCalculator.formatDecimal(result.damageDealt)

        // Level up banner
        if (result.levelUp) {
            sheetBinding.tvLevelUpBanner.visibility = View.VISIBLE
            sheetBinding.tvLevelUpBanner.text = if (isModern) {
                getString(R.string.battle_level_up_fmt, result.newLevel ?: 2)
            } else {
                "🎉 ${getString(R.string.battle_level_up_fmt, result.newLevel ?: 2)}!"
            }
        } else {
            sheetBinding.tvLevelUpBanner.visibility = View.GONE
        }

        // Defeat penalty alert
        if (!result.lostItem.isNullOrBlank()) {
            sheetBinding.tvLostItemBanner.visibility = View.VISIBLE
            sheetBinding.tvLostItemBanner.text = if (isModern) {
                getString(R.string.battle_lost_item_fmt, result.lostItem)
            } else {
                "⚠️ ${getString(R.string.battle_lost_item_fmt, result.lostItem)}!"
            }
        } else {
            sheetBinding.tvLostItemBanner.visibility = View.GONE
        }

        // Action buttons
        sheetBinding.btnFightAgain.setOnClickListener {
            sheet.dismiss()
            lastRenderedQuestion = null
            lastAnimatedTurnKey = null
            currentMonsterSpriteKey = null
            showBattleLoadingOverlay(binding.tvStageLabel.text.toString())
            viewModel.startBattle(areaId, monsterTypeStr, monsterIndex)
        }

        sheetBinding.btnReturnWorldMap.setOnClickListener {
            sheet.dismiss()
            findNavController().navigateUp()
        }

        resultBottomSheet = sheet
        sheet.show()
    }

    private fun attachModernBattleInteractions() {
        val settings = appContainer.engineSettingsManager
        listOf(
            binding.btnFlee,
            binding.btnReplayAudio,
            binding.btnShowPinyinHint,
            binding.btnSkipDelay,
            binding.btnOption0,
            binding.btnOption1,
            binding.btnOption2,
            binding.btnOption3,
            binding.btnSpeakMandarin,
            binding.btnCantSpeak,
            binding.btnWritingUndo,
            binding.btnWritingClear,
            binding.btnWritingSubmit,
            binding.btnQuickElixir,
        ).forEach { it.attachSpringPress(settings) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        loadingDismissRunnable?.let { _binding?.layoutBattleLoading?.removeCallbacks(it) }
        loadingDismissRunnable = null
        stopSpeechCapture()
        TtsHelper.stopAll(tts)
        tts?.shutdown()
        tts = null
        isTtsReady = false
        idleBreathingAnimator?.cancel()
        idleBreathingAnimator = null
        spriteAnimator?.stop()
        spriteAnimator = null
        currentMonsterSpriteKey = null
        petAttackResetRunnable?.let { _binding?.ivBattlePetSprite?.removeCallbacks(it) }
        petAttackResetRunnable = null
        petSpriteAnimator?.stop()
        petSpriteAnimator = null
        bagPotionAnimators.forEach { it.stop() }
        bagPotionAnimators.clear()
        lowHpDialog?.dismiss()
        lowHpDialog = null
        resultBottomSheet?.dismiss()
        resultBottomSheet = null
        _binding = null
    }

    companion object {
        const val ARG_AREA_ID = "areaId"
        const val ARG_MONSTER_TYPE = "monsterType"
        const val ARG_MONSTER_INDEX = "monsterIndex"

        private val BATTLE_TIPS = listOf(
            "💡 Tip: Eat Human Food from your Inventory outside battle for cheap 2x HP recovery! Save Red Potions for emergency % Max HP healing mid-battle!",
            "💡 Tip: Red Healing Potions restore 25% to 100% of your Max HP instantly during combat. Tap the 🎒 Bag button on your HP bar to drink one!",
            "💡 Tip: Normal monsters test pure Flashwords (Reading), while Elites & Bosses test Listening, Speaking, and Fill-in-the-Blank sentences with extra time!",
            "💡 Tip: Feed Pet Treats (Bones, Biscuits, Dried Koi) in the Sanctuary so your companion stays above 25% Affection and keeps its combat buff active!",
            "💡 Tip: Words you miss in battle are automatically saved to '🎯 Weak Words (Mistakes)' in the HSK Dictionary for focused review & Hanzi writing practice!",
            "💡 Tip: Bosses Enrage below 30% HP (+35% DMG)! Save a Greater or Supreme Healing Potion for the final phase of a Boss fight!",
        )
    }
}
