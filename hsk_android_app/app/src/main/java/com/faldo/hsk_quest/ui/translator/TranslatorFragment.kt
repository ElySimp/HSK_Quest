package com.faldo.hsk_quest.ui.translator

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.faldo.hsk_quest.MainActivity
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.model.TranslateResponse
import com.faldo.hsk_quest.data.model.TranslatorLanguage
import com.faldo.hsk_quest.databinding.FragmentTranslatorBinding
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.util.MandarinToneColorizer
import com.faldo.hsk_quest.util.TtsHelper
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.readableError
import com.faldo.hsk_quest.util.showHqToast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Bidirectional AI Translator supporting:
 * 1. Turn-taking Voice-to-Text translation (auto-detecting between 2 user-selected languages).
 * 2. Text-to-Text translation with tone-colored Pinyin & multi-language TTS playback.
 */
class TranslatorFragment : Fragment() {

    private var _binding: FragmentTranslatorBinding? = null
    private val binding get() = _binding!!

    private val viewModel: TranslatorViewModel by viewModels {
        TranslatorViewModel.factory(appContainer.translatorRepository)
    }

    private val wavRecorder = VoiceWavRecorder()
    private var pendingRecordingDirection: String? = null
    private var tts: TextToSpeech? = null
    private var isTtsReady: Boolean = false
    private lateinit var bubbleAdapter: TranslatorBubbleAdapter

    private val requestMicPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val pendingDir = pendingRecordingDirection
            pendingRecordingDirection = null
            if (granted && pendingDir != null) {
                startVoiceCapture(pendingDir)
            } else if (!granted) {
                showHqToast("Microphone permission is needed for live voice translation.")
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_translator_modern
        } else {
            R.layout.fragment_translator
        }
        val root = inflater.inflate(layoutRes, container, false)
        _binding = FragmentTranslatorBinding.bind(root)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val settings = appContainer.engineSettingsManager
        val isModern = requireContext().isModernTheme()

        if (isModern) {
            binding.translatorRoot.applyModernFloatingDockPadding()
        }
        (activity as? MainActivity)?.attachRecyclerScrollListener(binding.rvVoiceBubbles)

        initTextToSpeech()
        setupRecycler(isModern)
        setupControls(settings)
        observeViewModel()
    }

    private fun initTextToSpeech() {
        tts = TextToSpeech(requireContext().applicationContext) { status ->
            isTtsReady = (status == TextToSpeech.SUCCESS)
        }
    }

    private fun setupRecycler(isModern: Boolean) {
        bubbleAdapter = TranslatorBubbleAdapter(
            isModernTheme = isModern,
            onSpeakClick = { text, lang -> speakInLanguage(text, lang) },
            onCopyClick = { text -> copyToClipboard(text) },
        )
        binding.rvVoiceBubbles.apply {
            layoutManager = LinearLayoutManager(requireContext()).apply {
                stackFromEnd = true
            }
            adapter = bubbleAdapter
        }
    }

    private fun setupControls(settings: com.faldo.hsk_quest.data.local.EngineSettingsManager) {
        listOf(
            binding.btnSelectLangA,
            binding.btnSwapLangs,
            binding.btnSelectLangB,
            binding.btnModeVoice,
            binding.btnModeText,
            binding.btnMicLangA,
            binding.btnMicAuto,
            binding.btnMicLangB,
            binding.btnClearText,
            binding.btnRunTextTranslate,
            binding.btnTextSpeak,
            binding.btnTextCopy,
        ).forEach { it.attachSpringPress(settings) }

        binding.btnSelectLangA.setOnClickListener { showLanguagePicker(isSideA = true) }
        binding.btnSelectLangB.setOnClickListener { showLanguagePicker(isSideA = false) }
        binding.btnSwapLangs.setOnClickListener {
            if (!viewModel.isRecording.value && !viewModel.isTranslating.value) {
                viewModel.swapLanguages()
            }
        }

        binding.btnModeVoice.setOnClickListener { viewModel.setMode(TranslatorViewModel.Mode.VOICE) }
        binding.btnModeText.setOnClickListener {
            if (wavRecorder.isRecording) {
                wavRecorder.cancel()
                viewModel.setRecordingState(false)
            }
            viewModel.setMode(TranslatorViewModel.Mode.TEXT)
        }

        binding.switchAutoSpeak.setOnCheckedChangeListener { _, isChecked ->
            viewModel.setAutoSpeak(isChecked)
        }
        binding.btnClearVoiceHistory.setOnClickListener {
            viewModel.clearConversation()
        }

        binding.btnMicAuto.setOnClickListener { handleMicButtonClick("auto") }
        binding.btnMicLangA.setOnClickListener { handleMicButtonClick("a_to_b") }
        binding.btnMicLangB.setOnClickListener { handleMicButtonClick("b_to_a") }

        binding.btnClearText.setOnClickListener {
            binding.etTranslateInput.setText("")
            viewModel.clearTextResult()
        }
        binding.btnRunTextTranslate.setOnClickListener {
            hideKeyboard()
            viewModel.translateText(binding.etTranslateInput.text?.toString().orEmpty(), "auto")
        }
        binding.btnTextSpeak.setOnClickListener {
            val res = viewModel.textResult.value ?: return@setOnClickListener
            speakInLanguage(res.translatedText, TranslatorLanguage.fromCode(res.targetLanguage))
        }
        binding.btnTextCopy.setOnClickListener {
            val res = viewModel.textResult.value ?: return@setOnClickListener
            copyToClipboard(res.translatedText)
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        viewModel.langA,
                        viewModel.langB,
                        viewModel.nextExpectedSide,
                        viewModel.isRecording,
                        viewModel.isTranslating,
                    ) { langA, langB, nextSide, recording, translating ->
                        VoiceUiHeader(langA, langB, nextSide, recording, translating)
                    }.collect { ui ->
                        val b = _binding ?: return@collect
                        b.btnSelectLangA.text = ui.langA.displayName
                        b.btnSelectLangB.text = ui.langB.displayName
                        b.btnMicLangA.text = "🎙 ${ui.langA.shortBadge}"
                        b.btnMicLangB.text = "🎙 ${ui.langB.shortBadge}"

                        val activeDir = viewModel.activeRecordingDirection.value
                        b.btnMicAuto.text = when {
                            ui.recording && activeDir == "auto" -> "Stop ●"
                            ui.translating -> "Thinking..."
                            else -> "Auto ⇄"
                        }
                        if (ui.recording && activeDir == "a_to_b") {
                            b.btnMicLangA.text = "Stop ●"
                        }
                        if (ui.recording && activeDir == "b_to_a") {
                            b.btnMicLangB.text = "Stop ●"
                        }

                        val micButtonsEnabled = !ui.translating
                        b.btnMicAuto.isEnabled = micButtonsEnabled && (!ui.recording || activeDir == "auto")
                        b.btnMicLangA.isEnabled = micButtonsEnabled && (!ui.recording || activeDir == "a_to_b")
                        b.btnMicLangB.isEnabled = micButtonsEnabled && (!ui.recording || activeDir == "b_to_a")

                        b.tvVoiceTurnStatus.text = when {
                            ui.recording -> "Listening (${ui.langA.shortBadge} / ${ui.langB.shortBadge})..."
                            ui.translating -> "Translating speech with Gemini AI..."
                            ui.nextSide == "A" -> "Next turn: ${ui.langA.displayName} (or Auto)"
                            ui.nextSide == "B" -> "Next turn: ${ui.langB.displayName} (or Auto)"
                            else -> "Auto-detect: ${ui.langA.shortBadge} ⇄ ${ui.langB.shortBadge}"
                        }
                        b.tvVoiceRecordingHint.text = when {
                            ui.recording -> "Speak clearly now · Tap Stop when done"
                            ui.translating -> "Processing audio and translating..."
                            else -> "Tap a mic to speak · Tap again when finished"
                        }
                        if (!ui.recording) {
                            b.progressVoiceLevel.progress = 0
                        }

                        b.progressTextTranslate.visibility = if (ui.translating) View.VISIBLE else View.GONE
                        b.btnRunTextTranslate.isEnabled = !ui.translating
                    }
                }

                launch {
                    viewModel.activeMode.collect { mode ->
                        renderModeTabs(mode)
                    }
                }

                launch {
                    viewModel.turns.collect { turns ->
                        val b = _binding ?: return@collect
                        bubbleAdapter.submitList(turns) {
                            if (turns.isNotEmpty()) {
                                b.rvVoiceBubbles.scrollToPosition(turns.size - 1)
                            }
                        }
                        b.layoutVoiceEmpty.visibility = if (turns.isEmpty()) View.VISIBLE else View.GONE
                    }
                }

                launch {
                    viewModel.textResult.collect { result ->
                        renderTextResult(result)
                    }
                }

                launch {
                    viewModel.toastMessage.collect { msg ->
                        showHqToast(readableError(msg))
                    }
                }

                launch {
                    viewModel.speakEvent.collect { req ->
                        speakInLanguage(req.text, req.language)
                    }
                }
            }
        }
    }

    private data class VoiceUiHeader(
        val langA: TranslatorLanguage,
        val langB: TranslatorLanguage,
        val nextSide: String,
        val recording: Boolean,
        val translating: Boolean,
    )

    private fun renderModeTabs(mode: TranslatorViewModel.Mode) {
        val b = _binding ?: return
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        val isVoice = mode == TranslatorViewModel.Mode.VOICE

        b.layoutVoiceMode.visibility = if (isVoice) View.VISIBLE else View.GONE
        b.layoutTextMode.visibility = if (isVoice) View.GONE else View.VISIBLE

        val activeBg = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_accent_ivory else R.color.hq_gold,
        )
        val activeText = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_accent_on else R.color.hq_bg_deep,
        )
        val inactiveBg = if (isModern) {
            Color.TRANSPARENT
        } else {
            ContextCompat.getColor(ctx, R.color.hq_surface)
        }
        val inactiveText = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_text_secondary else R.color.hq_text_secondary,
        )

        if (isVoice) {
            b.btnModeVoice.setBackgroundColor(activeBg)
            b.btnModeVoice.setTextColor(activeText)
            b.btnModeText.setBackgroundColor(inactiveBg)
            b.btnModeText.setTextColor(inactiveText)
            if (isModern) {
                b.btnModeVoice.iconTint = android.content.res.ColorStateList.valueOf(activeText)
                b.btnModeText.iconTint = android.content.res.ColorStateList.valueOf(inactiveText)
            }
        } else {
            b.btnModeVoice.setBackgroundColor(inactiveBg)
            b.btnModeVoice.setTextColor(inactiveText)
            b.btnModeText.setBackgroundColor(activeBg)
            b.btnModeText.setTextColor(activeText)
            if (isModern) {
                b.btnModeVoice.iconTint = android.content.res.ColorStateList.valueOf(inactiveText)
                b.btnModeText.iconTint = android.content.res.ColorStateList.valueOf(activeText)
            }
        }
    }

    private fun renderTextResult(res: TranslateResponse?) {
        val b = _binding ?: return
        if (res == null) {
            b.cardTextResult.visibility = View.GONE
            return
        }
        val srcLang = TranslatorLanguage.fromCode(res.detectedLanguage)
        val tgtLang = TranslatorLanguage.fromCode(res.targetLanguage)
        b.cardTextResult.visibility = View.VISIBLE
        b.tvTextResultLang.text = "${srcLang.displayName} → ${tgtLang.displayName}"
        b.tvTextResultOutput.text = res.translatedText

        val srcPinyin = res.sourcePinyin?.trim().orEmpty()
        if (srcPinyin.isNotEmpty()) {
            b.tvTextSourcePinyin.visibility = View.VISIBLE
            b.tvTextSourcePinyin.text = "Input: ${MandarinToneColorizer.colorizePinyin(srcPinyin)}"
        } else {
            b.tvTextSourcePinyin.visibility = View.GONE
        }

        val tgtPinyin = res.translatedPinyin?.trim().orEmpty()
        if (tgtPinyin.isNotEmpty()) {
            b.tvTextResultPinyin.visibility = View.VISIBLE
            b.tvTextResultPinyin.text = MandarinToneColorizer.colorizePinyin(tgtPinyin)
        } else {
            b.tvTextResultPinyin.visibility = View.GONE
        }
    }

    private fun handleMicButtonClick(direction: String) {
        if (viewModel.isTranslating.value) return
        if (wavRecorder.isRecording) {
            wavRecorder.stop()
            return
        }
        val hasPerm = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) {
            pendingRecordingDirection = direction
            requestMicPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        startVoiceCapture(direction)
    }

    private fun startVoiceCapture(direction: String) {
        // Stop active TTS playback immediately so the mic never records speaker echo.
        runCatching { tts?.stop() }
        viewModel.setRecordingState(true, direction)

        wavRecorder.start(object : VoiceWavRecorder.Listener {
            override fun onRecordingStarted() {
                _binding?.progressVoiceLevel?.progress = 5
            }

            override fun onAmplitude(rmsNormalized: Float) {
                _binding?.progressVoiceLevel?.progress = (rmsNormalized * 100f).toInt().coerceIn(4, 100)
            }

            override fun onRecordingCompleted(wavBytes: ByteArray) {
                _binding?.progressVoiceLevel?.progress = 0
                viewModel.submitVoiceWav(wavBytes, direction)
            }

            override fun onRecordingError(message: String) {
                _binding?.progressVoiceLevel?.progress = 0
                viewModel.emitRecordingError(message)
            }
        })
    }

    private fun showLanguagePicker(isSideA: Boolean) {
        if (viewModel.isRecording.value || viewModel.isTranslating.value) return
        val languages = TranslatorLanguage.entries
        val labels = languages.map { it.displayName }.toTypedArray()
        val currentCode = if (isSideA) viewModel.langA.value.code else viewModel.langB.value.code
        val checked = languages.indexOfFirst { it.code == currentCode }.coerceAtLeast(0)
        val title = if (isSideA) "Select Language A" else "Select Language B"

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setSingleChoiceItems(labels, checked) { dlg, which ->
                val chosen = languages[which]
                if (isSideA) {
                    viewModel.setLangA(chosen)
                } else {
                    viewModel.setLangB(chosen)
                }
                dlg.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun speakInLanguage(text: String, language: TranslatorLanguage) {
        if (text.isBlank()) return
        val engine = tts
        if (engine == null || !isTtsReady) {
            showHqToast("Voice playback is initializing...")
            return
        }
        val settings = appContainer.engineSettingsManager
        if (language.isMandarin) {
            engine.language = Locale.SIMPLIFIED_CHINESE
            TtsHelper.speakMandarin(engine, text, settings, "tr_tts_${System.currentTimeMillis()}")
            return
        }
        val locale = Locale.forLanguageTag(language.localeTag)
        val res = engine.setLanguage(locale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            showHqToast("${language.displayName} voice pack is unavailable on this device.")
            return
        }
        val volume = settings.ttsVolume.value.coerceIn(0f, 1f)
        if (volume <= 0.001f) return
        engine.setPitch(1.0f)
        engine.setSpeechRate(settings.ttsSpeechRate.value)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume)
        }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, "tr_tts_${System.currentTimeMillis()}")
    }

    private fun copyToClipboard(text: String) {
        if (text.isBlank()) return
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Translation", text))
        showHqToast("Copied translation to clipboard")
    }

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etTranslateInput.windowToken, 0)
    }

    override fun onPause() {
        super.onPause()
        if (wavRecorder.isRecording) {
            wavRecorder.cancel()
            viewModel.setRecordingState(false)
        }
        runCatching { tts?.stop() }
    }

    override fun onDestroyView() {
        wavRecorder.cancel()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        _binding = null
        super.onDestroyView()
    }
}
