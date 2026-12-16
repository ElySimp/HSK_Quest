package com.faldo.hsk_quest.ui.practice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.PointF
import android.graphics.Typeface
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.faldo.hsk_quest.MainActivity
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.local.DictionaryEntry
import com.faldo.hsk_quest.data.local.HskJsonLoader
import com.faldo.hsk_quest.data.model.HskTerm
import com.faldo.hsk_quest.databinding.FragmentPracticeBinding
import com.faldo.hsk_quest.engine.AudioNoiseLevel
import com.faldo.hsk_quest.engine.HandwritingEngineRegistry
import com.faldo.hsk_quest.engine.MandarinAudioFeatureExtractor
import com.faldo.hsk_quest.engine.SpeechGrade
import com.faldo.hsk_quest.ui.battle.CanvasWritingView
import com.faldo.hsk_quest.ui.battle.Pcm16kAudioRecorder
import com.faldo.hsk_quest.ui.ocr.CameraOcrFragment
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernFloatingDockPadding
import com.faldo.hsk_quest.ui.theme.ThemeTokens.applyModernSheetChrome
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrRes
import com.faldo.hsk_quest.util.MandarinToneColorizer
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.showHqToast
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Pleco-Style HSK 1-9 Searchable Dictionary & Writing Lab.
 * Supports:
 * 1. Instant single-word and multi-word / sentence segmentation search (e.g. "wo ai ni", "今天我吃苹果")
 *    with visual divider lines separating each word's matches.
 * 2. Live Handwriting Brush Input (🖌️) with real-time Hanzi candidate suggestions below the canvas.
 * 3. Mandarin TextToSpeech pronunciation, voice recording comparison, and Hanzi watermark stroke tracing.
 */
class PracticeFragment : Fragment() {

    private var _binding: FragmentPracticeBinding? = null
    private val binding get() = _binding!!

    private val pcmAudioRecorder = Pcm16kAudioRecorder()
    private var pendingRecordingCallback: (() -> Unit)? = null

    private var tts: TextToSpeech? = null
    private var isTtsReady: Boolean = false

    private val dictionaryAdapter = DictionaryAdapter()
    private var selectedLevelFilter: Int? = null
    private var searchJob: Job? = null
    private var handwritingJob: Job? = null
    private var isHandwritingTabActive: Boolean = false
    private var activePracticeSheet: BottomSheetDialog? = null

    private sealed interface DictionaryListItem {
        data class WordDivider(
            val segmentIndex: Int,
            val totalSegments: Int,
            val rawToken: String,
            val primaryHanzi: String,
            val primaryPinyin: String,
            val primaryEnglish: String,
        ) : DictionaryListItem

        data class Entry(
            val entry: DictionaryEntry,
        ) : DictionaryListItem
    }

    private val requestAudioPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) {
                pendingRecordingCallback?.invoke()
                pendingRecordingCallback = null
            } else {
                pendingRecordingCallback = null
                showHqToast("Microphone permission is required to record pronunciation.")
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_practice_modern
        } else {
            R.layout.fragment_practice
        }
        val root = inflater.inflate(layoutRes, container, false)
        _binding = FragmentPracticeBinding.bind(root)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        initTextToSpeech()
        setupRecyclerView()
        setupSearchAndFilters()
        setupHandwritingPanel()
        setupCameraOcrResultListener()
        selectDictionaryTab(isWritingTab = false)
        executeSearch(immediate = true)
        binding.rvDictionary.applyModernFloatingDockPadding()
        binding.layoutHandwritingPanel.applyModernFloatingDockPadding()
        (activity as? MainActivity)?.attachRecyclerScrollListener(binding.rvDictionary)
    }

    private fun setupCameraOcrResultListener() {
        parentFragmentManager.setFragmentResultListener(
            CameraOcrFragment.RESULT_KEY_OCR,
            viewLifecycleOwner,
        ) { _, bundle ->
            val detected = bundle.getString(CameraOcrFragment.EXTRA_DETECTED_HANZI)?.trim().orEmpty()
            if (detected.isNotEmpty()) {
                binding.chipLevelAll.isChecked = true
                selectedLevelFilter = null
                binding.etDictSearch.setText(detected)
                binding.etDictSearch.setSelection(detected.length)
                executeSearch(immediate = true)
            }
        }
    }

    private fun initTextToSpeech() {
        tts = TextToSpeech(requireContext().applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val engine = tts ?: return@TextToSpeech
                val result = engine.setLanguage(Locale.SIMPLIFIED_CHINESE)
                isTtsReady = if (
                    result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    val fallback = engine.setLanguage(Locale.CHINA)
                    fallback != TextToSpeech.LANG_MISSING_DATA &&
                        fallback != TextToSpeech.LANG_NOT_SUPPORTED
                } else {
                    true
                }
            }
        }
    }

    private fun speakMandarin(hanzi: String) {
        val settings = appContainer.engineSettingsManager
        val edgeAvailable = com.faldo.hsk_quest.util.TtsHelper.canAttemptEdgeTts(settings)
        val engine = if (isTtsReady) tts else null
        if (edgeAvailable || engine != null) {
            com.faldo.hsk_quest.util.TtsHelper.speakMandarin(
                tts = engine,
                text = hanzi,
                settings = settings,
                utteranceId = "hsk_tts_${System.currentTimeMillis()}",
                onErrorToast = { msg ->
                    if (isAdded) {
                        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    }
                },
            )
        } else {
            Toast.makeText(
                requireContext(),
                "Speaking: $hanzi (Mandarin TTS initializing or voice pack unavailable)",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun setupRecyclerView() {
        binding.rvDictionary.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = dictionaryAdapter
            setHasFixedSize(false)
        }
    }

    private fun setupSearchAndFilters() {
        binding.etDictSearch.doAfterTextChanged { editable ->
            val hasText = !editable.isNullOrEmpty()
            binding.btnClearSearch.visibility = if (hasText) View.VISIBLE else View.GONE
            executeSearch(immediate = false)
        }

        binding.etDictSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard()
                if (isHandwritingTabActive) {
                    selectDictionaryTab(isWritingTab = false)
                }
                executeSearch(immediate = true)
                true
            } else {
                false
            }
        }

        binding.btnClearSearch.setOnClickListener {
            binding.etDictSearch.setText("")
            executeSearch(immediate = true)
        }

        binding.chipGroupDictLevel.setOnCheckedStateChangeListener { _, checkedIds ->
            val checkedId = checkedIds.firstOrNull() ?: R.id.chip_level_all
            selectedLevelFilter = when (checkedId) {
                R.id.chip_level_all -> null
                R.id.chip_level_weak -> -1
                R.id.chip_level_1 -> 1
                R.id.chip_level_2 -> 2
                R.id.chip_level_3 -> 3
                R.id.chip_level_4 -> 4
                R.id.chip_level_5 -> 5
                R.id.chip_level_6 -> 6
                R.id.chip_level_7 -> 7
                else -> null
            }
            executeSearch(immediate = true)
        }
    }

    private fun selectDictionaryTab(isWritingTab: Boolean) {
        val b = _binding ?: return
        isHandwritingTabActive = isWritingTab
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()

        b.scrollDictLevel.visibility = if (isWritingTab) View.GONE else View.VISIBLE

        val activeBg = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_accent_ivory else R.color.hq_gold,
        )
        val activeText = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_accent_on else R.color.hq_bg_deep,
        )
        val inactiveBg = if (isModern) {
            android.graphics.Color.TRANSPARENT
        } else {
            ContextCompat.getColor(ctx, R.color.hq_surface)
        }
        val inactiveText = ContextCompat.getColor(
            ctx,
            if (isModern) R.color.modern_text_secondary else R.color.hq_text_secondary,
        )

        if (isWritingTab) {
            b.layoutKeyboardTab.visibility = View.GONE
            b.layoutHandwritingPanel.visibility = View.VISIBLE
            b.btnTabKeyboard.setBackgroundColor(inactiveBg)
            b.btnTabKeyboard.setTextColor(inactiveText)
            b.btnTabHandwriting.setBackgroundColor(activeBg)
            b.btnTabHandwriting.setTextColor(activeText)
            if (isModern) {
                b.btnTabKeyboard.iconTint = android.content.res.ColorStateList.valueOf(inactiveText)
                b.btnTabHandwriting.iconTint = android.content.res.ColorStateList.valueOf(activeText)
            }
            hideKeyboard()
        } else {
            b.layoutHandwritingPanel.visibility = View.GONE
            b.layoutKeyboardTab.visibility = View.VISIBLE
            b.btnTabKeyboard.setBackgroundColor(activeBg)
            b.btnTabKeyboard.setTextColor(activeText)
            b.btnTabHandwriting.setBackgroundColor(inactiveBg)
            b.btnTabHandwriting.setTextColor(inactiveText)
            if (isModern) {
                b.btnTabKeyboard.iconTint = android.content.res.ColorStateList.valueOf(activeText)
                b.btnTabHandwriting.iconTint = android.content.res.ColorStateList.valueOf(inactiveText)
            }
        }
    }

    /**
     * Configures the 2-Tab Handwriting input experience with a full-screen writing canvas
     * and a compact candidate suggestion strip docked at the bottom.
     */
    private fun setupHandwritingPanel() {
        binding.btnOpenCameraOcr.setOnClickListener {
            hideKeyboard()
            findNavController().navigate(R.id.action_practice_to_camera_ocr)
        }
        binding.btnOpenTranslator.setOnClickListener {
            hideKeyboard()
            findNavController().navigate(R.id.action_practice_to_translator)
        }

        binding.btnTabKeyboard.setOnClickListener {
            selectDictionaryTab(isWritingTab = false)
        }

        binding.btnTabHandwriting.setOnClickListener {
            selectDictionaryTab(isWritingTab = true)
        }

        binding.btnHwUndo.setOnClickListener {
            binding.canvasHandwritingSearch.undoLastStroke()
        }

        binding.btnHwClear.setOnClickListener {
            binding.canvasHandwritingSearch.clear()
        }

        binding.btnHwBackspace.setOnClickListener {
            val current = binding.etDictSearch.text?.toString().orEmpty()
            if (current.isNotEmpty()) {
                val updated = current.substring(0, current.offsetByCodePoints(current.length, -1))
                binding.etDictSearch.setText(updated)
                binding.etDictSearch.setSelection(updated.length)
                executeSearch(immediate = true)
            }
        }

        binding.canvasHandwritingSearch.onStrokesChanged = { strokes ->
            updateHandwritingCandidates(strokes)
        }
    }

    private fun updateHandwritingCandidates(strokes: List<List<PointF>>) {
        handwritingJob?.cancel()
        val b = _binding ?: return

        val isModern = requireContext().isModernTheme()
        if (strokes.isEmpty()) {
            b.tvHwStatus.text = if (isModern) "Draw a Hanzi" else "✍️ Draw a Hanzi"
            b.llHwCandidates.removeAllViews()
            b.tvHwEmptyHint.text = "Draw a Hanzi above"
            b.tvHwEmptyHint.visibility = View.VISIBLE
            return
        }

        b.tvHwStatus.text = if (isModern) "Strokes: ${strokes.size} · Matching..." else "✍️ Strokes: ${strokes.size} · Matching..."
        handwritingJob = viewLifecycleOwner.lifecycleScope.launch {
            val allEntries = appContainer.hskJsonLoader.loadDictionaryEntries(null)
            val result = HandwritingEngineRegistry.activeRecognizer.recognizeWithMultiCharSupport(
                strokes = strokes,
                allEntries = allEntries,
                limit = 14,
            )
            val candidates = result.candidates
            val bindingNow = _binding ?: return@launch
            bindingNow.llHwCandidates.removeAllViews()

            if (candidates.isEmpty()) {
                bindingNow.tvHwEmptyHint.text = "Keep drawing strokes..."
                bindingNow.tvHwEmptyHint.visibility = View.VISIBLE
                return@launch
            }

            bindingNow.tvHwEmptyHint.visibility = View.GONE
            val isDev = appContainer.engineSettingsManager.devModeUnlocked.value
            val hwLatencySuffix = if (isDev) " (${result.inferenceLatencyMs}ms TFLite)" else ""
            bindingNow.tvHwStatus.text = if (requireContext().isModernTheme()) {
                "Strokes: ${strokes.size} · Ready$hwLatencySuffix"
            } else {
                "✍️ Strokes: ${strokes.size} · Ready$hwLatencySuffix"
            }

            val ctx = requireContext()
            val cardRaisedBg = ctx.resolveAttrRes(R.attr.hqCardRaisedBg, R.drawable.bg_card_raised)
            val cardBg = ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card)
            val toneEnabled = appContainer.engineSettingsManager.toneColorsEnabled.value
            candidates.forEachIndexed { index, candidate ->
                val chip = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    minimumWidth = dp(56)
                    setBackgroundResource(if (index == 0) cardRaisedBg else cardBg)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        marginEnd = dp(8)
                    }
                    isClickable = true
                    isFocusable = true
                    attachSpringPress(appContainer.engineSettingsManager)
                }

                val tvChar = TextView(ctx).apply {
                    setTextColor(
                        ContextCompat.getColor(
                            ctx,
                            if (index == 0) R.color.hq_gold else R.color.hq_text_primary,
                        ),
                    )
                    text = MandarinToneColorizer.colorizeHanzi(candidate.hanzi, candidate.pinyin, toneEnabled)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                }

                val tvSub = TextView(ctx).apply {
                    setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
                    text = MandarinToneColorizer.colorizePinyin(candidate.pinyin, toneEnabled)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    gravity = Gravity.CENTER
                }

                chip.addView(tvChar)
                chip.addView(tvSub)

                chip.setOnClickListener {
                    val existing = bindingNow.etDictSearch.text?.toString().orEmpty()
                    val nextQuery = existing + candidate.hanzi
                    bindingNow.etDictSearch.setText(nextQuery)
                    bindingNow.etDictSearch.setSelection(nextQuery.length)
                    bindingNow.canvasHandwritingSearch.clear()
                    bindingNow.tvHwStatus.text = "✓ Added ${candidate.hanzi}"
                    executeSearch(immediate = true)
                }

                bindingNow.llHwCandidates.addView(chip)
            }
        }
    }

    private fun hideKeyboard() {
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        view?.windowToken?.let { token ->
            imm?.hideSoftInputFromWindow(token, 0)
        }
    }

    private fun executeSearch(immediate: Boolean) {
        searchJob?.cancel()
        searchJob = viewLifecycleOwner.lifecycleScope.launch {
            if (!immediate) {
                delay(120L)
            }
            val query = _binding?.etDictSearch?.text?.toString().orEmpty()
            val filter = selectedLevelFilter

            val isModern = requireContext().isModernTheme()
            val levelDesc = when (filter) {
                null -> "All HSK 1–9"
                -1 -> if (isModern) "Weak Words" else "🎯 Weak Words (Mistakes)"
                in 1..6 -> "HSK $filter"
                else -> "HSK 7–9"
            }

            if (filter == -1) {
                val username = appContainer.tokenManager.getUsername() ?: "guest"
                val weakWords = appContainer.vocabMasteryDao.getWeakWords(username)
                val qNorm = HskJsonLoader.normalizePinyin(query.trim())
                val results = weakWords.mapIndexed { idx, w ->
                    val label = if (w.hskLevel in 7..9) "HSK 7–9" else "HSK ${w.hskLevel}"
                    val norm = HskJsonLoader.normalizePinyin(w.pinyin)
                    DictionaryEntry(
                        levelLabel = label,
                        levelKey = w.hskLevel,
                        term = HskTerm(
                            number = idx + 1,
                            simplified = w.hanzi,
                            traditional = null,
                            pinyin = w.pinyin,
                            english = w.english,
                            partOfSpeech = "⚠️ Wrong: ${w.wrongCount}x · Mastery: ${w.masteryScore}%",
                        ),
                        normalizedPinyin = norm,
                        compactPinyin = norm.replace(" ", ""),
                    )
                }.filter { entry ->
                    if (qNorm.isBlank()) {
                        true
                    } else {
                        entry.term.simplified.contains(query.trim()) ||
                            entry.normalizedPinyin.contains(qNorm) ||
                            entry.compactPinyin.contains(qNorm.replace(" ", "")) ||
                            entry.term.english.lowercase().contains(qNorm)
                    }
                }

                val b = _binding ?: return@launch
                b.cardSentenceBreakdown.visibility = View.GONE
                dictionaryAdapter.submitList(results.map { DictionaryListItem.Entry(it) })
                b.tvDictCount.text = if (query.isBlank()) {
                    "Showing ${results.size} words ($levelDesc) · Tap any word to listen & trace"
                } else {
                    "Found ${results.size} matches in $levelDesc · Tap any word to listen & trace"
                }
                updateEmptyState(results.isEmpty(), isWeakFilter = true)
                return@launch
            }

            val smartResponse = appContainer.hskJsonLoader.searchSmartDictionary(
                query = query,
                levelFilter = filter,
                limit = 120,
            )

            val b = _binding ?: return@launch

            if (smartResponse.isMultiWordSentence && smartResponse.segments.size >= 2) {
                b.cardSentenceBreakdown.visibility = View.VISIBLE
                val toneEnabled = appContainer.engineSettingsManager.toneColorsEnabled.value
                val headerSb = android.text.SpannableStringBuilder(
                    if (isModern) "Sentence (${smartResponse.segments.size} words): "
                    else "🧩 Sentence (${smartResponse.segments.size} words): "
                ).apply {
                    append(
                        MandarinToneColorizer.colorizeHanzi(
                            smartResponse.sentenceSummaryHanzi,
                            smartResponse.sentenceSummaryPinyin,
                            toneEnabled,
                        ),
                    )
                    append(" (")
                    append(
                        MandarinToneColorizer.colorizePinyin(
                            smartResponse.sentenceSummaryPinyin,
                            toneEnabled,
                        ),
                    )
                    append(")")
                }
                b.tvSentenceHeader.text = headerSb
                b.tvSentenceGloss.text = smartResponse.sentenceSummaryEnglish
                b.btnSpeakSentence.setOnClickListener {
                    speakMandarin(smartResponse.sentenceSummaryHanzi)
                }

                val totalSegs = smartResponse.segments.size
                val listItems = ArrayList<DictionaryListItem>()
                for (segment in smartResponse.segments) {
                    val primary = segment.primaryEntry.term
                    listItems.add(
                        DictionaryListItem.WordDivider(
                            segmentIndex = segment.segmentIndex,
                            totalSegments = totalSegs,
                            rawToken = segment.rawToken,
                            primaryHanzi = primary.simplified,
                            primaryPinyin = primary.pinyin,
                            primaryEnglish = primary.english,
                        ),
                    )
                    for (match in segment.matches) {
                        listItems.add(DictionaryListItem.Entry(match))
                    }
                }

                dictionaryAdapter.submitList(listItems)
                b.tvDictCount.text =
                    "Segmented into $totalSegs words (${smartResponse.flatEntries.size} matches) · Separated by word below"
                updateEmptyState(listItems.isEmpty(), isWeakFilter = false)
            } else {
                b.cardSentenceBreakdown.visibility = View.GONE
                val entries = smartResponse.flatEntries
                dictionaryAdapter.submitList(entries.map { DictionaryListItem.Entry(it) })

                val countLabel = if (entries.size >= 120) {
                    "Showing top ${entries.size} words ($levelDesc) · Type to search specific words"
                } else if (query.isBlank()) {
                    "Showing ${entries.size} words ($levelDesc) · Tap any word to evaluate & trace"
                } else {
                    "Found ${entries.size} matches in $levelDesc · Tap any word to evaluate & trace"
                }
                b.tvDictCount.text = countLabel
                updateEmptyState(entries.isEmpty(), isWeakFilter = false)
            }
        }
    }

    private fun updateEmptyState(isEmpty: Boolean, isWeakFilter: Boolean) {
        val b = _binding ?: return
        if (isEmpty) {
            b.tvDictEmpty.text = if (isWeakFilter) {
                "No weak words recorded yet! 🎉\nAny HSK words you miss during combat will automatically appear here for focused review."
            } else {
                "No matching HSK vocabulary found.\nTry searching a word (你好 / ni hao), a sentence (wo ai ni / 我爱你), or switch to Write Hanzi."
            }
            b.tvDictEmpty.visibility = View.VISIBLE
            b.rvDictionary.visibility = View.GONE
        } else {
            b.tvDictEmpty.visibility = View.GONE
            b.rvDictionary.visibility = View.VISIBLE
        }
    }

    private fun showWordPracticeSheet(entry: DictionaryEntry) {
        activePracticeSheet?.dismiss()
        pcmAudioRecorder.cancel()

        val ctx = requireContext()
        val sheet = BottomSheetDialog(ctx)
        sheet.applyModernSheetChrome()
        activePracticeSheet = sheet
        val sheetBgRes = ctx.resolveAttrRes(R.attr.hqSheetBg, R.drawable.bg_card_raised)
        val cardBgRes = ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card)
        val statPillBgRes = ctx.resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)
        val featuredBgRes = ctx.resolveAttrRes(R.attr.hqCardFeaturedBg, R.drawable.bg_card_gold_border)
        val toneEnabled = appContainer.engineSettingsManager.toneColorsEnabled.value

        val scrollRoot = ScrollView(ctx).apply {
            isFillViewport = true
            setBackgroundResource(sheetBgRes)
        }

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val padH = dp(18)
            val padV = dp(18)
            setPadding(padH, padV, padH, padV)
        }
        scrollRoot.addView(
            container,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        // Top Header: Large Hanzi + Traditional (if distinct), Pinyin, Badges, English
        val headerRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val hanziDisplay = buildHanziDisplay(entry)
        val tvHanzi = TextView(ctx).apply {
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            text = MandarinToneColorizer.colorizeHanzi(hanziDisplay, entry.term.pinyin, toneEnabled)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 40f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val badgeText = buildString {
            append(entry.levelLabel)
            if (!entry.term.partOfSpeech.isNullOrBlank()) {
                append(" · [")
                append(entry.term.partOfSpeech)
                append("]")
            }
        }
        val tvBadge = TextView(ctx).apply {
            text = badgeText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            setBackgroundResource(statPillBgRes)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            typeface = Typeface.DEFAULT_BOLD
        }

        headerRow.addView(tvHanzi)
        headerRow.addView(tvBadge)
        container.addView(headerRow)

        val tvPinyin = TextView(ctx).apply {
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
            text = MandarinToneColorizer.colorizePinyin(entry.term.pinyin, toneEnabled)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(4), 0, 0)
        }
        container.addView(tvPinyin)

        val tvEnglish = TextView(ctx).apply {
            text = entry.term.english
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
            setPadding(0, dp(6), 0, dp(12))
        }
        container.addView(tvEnglish)

        // Audio & ToneNet AI Pronunciation Evaluator Card
        val audioCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(cardBgRes)
            val p = dp(12)
            setPadding(p, p, p, p)
        }

        val btnListenTts = MaterialButton(ctx).apply {
            text = "🔊 Listen (TTS): ${entry.term.simplified}"
            isAllCaps = false
            setBackgroundColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_bg_deep))
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener {
                speakMandarin(entry.term.simplified)
            }
        }
        audioCard.addView(
            btnListenTts,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        val evaluator = appContainer.mandarinToneEvaluator
        val isSupportedByToneNet = evaluator != null &&
            evaluator.isTermSupported(entry.term.pinyin)

        val btnEvaluateSpeech = MaterialButton(ctx).apply {
            text = "🎙️ Evaluate Pronunciation (AI)"
            isAllCaps = false
            isEnabled = isSupportedByToneNet
            setBackgroundColor(
                ContextCompat.getColor(
                    ctx,
                    if (isSupportedByToneNet) R.color.hq_jade else R.color.hq_surface_high,
                )
            )
            setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (isSupportedByToneNet) R.color.hq_bg_deep else R.color.hq_text_muted,
                )
            )
            typeface = Typeface.DEFAULT_BOLD
        }

        val tvAudioStatus = TextView(ctx).apply {
            text = when {
                evaluator == null -> "ToneNet ML model unavailable on this device. Use Listen (TTS) above to practice."
                !isSupportedByToneNet -> "AI Tone Evaluation supports 1–4 syllable HSK words. Listen with Mandarin TTS above."
                else -> "Tap Evaluate Pronunciation and speak \"${entry.term.simplified}\" (${entry.term.pinyin}) aloud."
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_secondary))
            setPadding(0, dp(8), 0, dp(6))
        }

        val tvNoiseBanner = TextView(ctx).apply {
            visibility = View.GONE
            setBackgroundResource(statPillBgRes)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
        }

        val tvSyllableDetail = TextView(ctx).apply {
            visibility = View.GONE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
            setPadding(0, dp(6), 0, dp(2))
        }

        var speechEvalJob: Job? = null
        var isEvaluatingSpeech = false

        val startSpeechEvaluation = {
            if (!isEvaluatingSpeech && evaluator != null && isSupportedByToneNet) {
                if (pcmAudioRecorder.isRecording) {
                    btnEvaluateSpeech.isEnabled = false
                    btnEvaluateSpeech.text = "⏳ Analyzing tones..."
                    pcmAudioRecorder.stop()
                } else {
                    btnEvaluateSpeech.isEnabled = false
                    btnEvaluateSpeech.text = "🎙️ Starting mic..."
                    tvNoiseBanner.visibility = View.GONE
                    tvSyllableDetail.visibility = View.GONE
                    tvAudioStatus.text = "🎙️ Speak \"${entry.term.simplified}\" clearly now..."
                    tvAudioStatus.setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))

                    pcmAudioRecorder.start(object : Pcm16kAudioRecorder.Listener {
                        override fun onRecordingStarted() {
                            if (activePracticeSheet !== sheet) return
                            btnEvaluateSpeech.isEnabled = true
                            btnEvaluateSpeech.text = "⏹️ Tap to Stop & Score"
                        }

                        override fun onAmplitude(rmsNormalized: Float) {
                            if (activePracticeSheet !== sheet || isEvaluatingSpeech) return
                            val bars = when {
                                rmsNormalized >= 0.45f -> "▂▄▆█"
                                rmsNormalized >= 0.22f -> "▂▄▆"
                                rmsNormalized >= 0.08f -> "▂▄"
                                else -> "▂"
                            }
                            btnEvaluateSpeech.text = "⏹️ Stop & Score ($bars)"
                        }

                        override fun onRecordingCompleted(samples: FloatArray) {
                            if (activePracticeSheet !== sheet) return
                            if (!MandarinAudioFeatureExtractor.hasAudibleSpeech(samples)) {
                                btnEvaluateSpeech.isEnabled = true
                                btnEvaluateSpeech.text = "🎙️ Evaluate Pronunciation (AI)"
                                tvAudioStatus.text = "⚠️ Mic didn't catch clear speech. Speak closer to the mic and try again."
                                tvAudioStatus.setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                                return
                            }

                            isEvaluatingSpeech = true
                            btnEvaluateSpeech.isEnabled = false
                            btnEvaluateSpeech.text = "⏳ Scoring pronunciation..."
                            speechEvalJob?.cancel()
                            speechEvalJob = viewLifecycleOwner.lifecycleScope.launch {
                                val result = withContext(Dispatchers.Default) {
                                    evaluator.evaluateAudio(
                                        wav16k = samples,
                                        targetPinyin = entry.term.pinyin,
                                        hanzi = entry.term.simplified,
                                    )
                                }
                                isEvaluatingSpeech = false
                                if (activePracticeSheet !== sheet) return@launch
                                btnEvaluateSpeech.isEnabled = true
                                btnEvaluateSpeech.text = "🎙️ Evaluate Again (AI)"

                                if (result == null) {
                                    tvAudioStatus.text = "⚠️ Could not evaluate this term. Listen via TTS above."
                                    tvAudioStatus.setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                                    return@launch
                                }

                                val gradeColor = when (result.grade) {
                                    SpeechGrade.EXACT_MATCH -> R.color.hq_jade
                                    SpeechGrade.TONE_LENIENT_MATCH -> R.color.hq_gold
                                    SpeechGrade.NO_MATCH -> R.color.hq_crimson
                                }
                                tvAudioStatus.setTextColor(ContextCompat.getColor(ctx, gradeColor))
                                tvAudioStatus.text =
                                    "${result.feedback}\nTone Accuracy: ${result.toneScorePct.toInt()}% · Phoneme Match: ${result.phoneSimPct.toInt()}%"

                                if (result.syllableReports.isNotEmpty()) {
                                    val breakdown = result.syllableReports.joinToString("  |  ") { rep ->
                                        if (rep.toneOk) {
                                            "${rep.display}: T${rep.expectedTone} ✓"
                                        } else {
                                            "${rep.display}: T${rep.expectedTone} ✗ (heard T${rep.predictedTone})"
                                        }
                                    }
                                    tvSyllableDetail.visibility = View.VISIBLE
                                    tvSyllableDetail.text = "Syllables: $breakdown"
                                }

                                val quality = result.audioQuality
                                if (quality != null) {
                                    tvNoiseBanner.visibility = View.VISIBLE
                                    when (quality.noiseLevel) {
                                        AudioNoiseLevel.NOISY -> {
                                            tvNoiseBanner.setTextColor(ContextCompat.getColor(ctx, R.color.hq_crimson))
                                            tvNoiseBanner.text = quality.warningMessage
                                        }
                                        AudioNoiseLevel.MODERATE -> {
                                            tvNoiseBanner.setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                                            tvNoiseBanner.text = quality.warningMessage
                                        }
                                        AudioNoiseLevel.CLEAN -> {
                                            tvNoiseBanner.setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
                                            tvNoiseBanner.text = "🔇 Audio Quality: Clean (SNR ${quality.snrDb.toInt()} dB)"
                                        }
                                    }
                                }
                            }
                        }

                        override fun onRecordingError(message: String) {
                            isEvaluatingSpeech = false
                            if (activePracticeSheet !== sheet) return
                            btnEvaluateSpeech.isEnabled = true
                            btnEvaluateSpeech.text = "🎙️ Evaluate Pronunciation (AI)"
                            tvAudioStatus.text = "⚠️ Mic error: $message"
                            tvAudioStatus.setTextColor(ContextCompat.getColor(ctx, R.color.hq_crimson))
                        }
                    })
                }
            }
        }

        btnEvaluateSpeech.setOnClickListener {
            if (pcmAudioRecorder.isRecording) {
                startSpeechEvaluation()
            } else if (hasAudioPermission()) {
                startSpeechEvaluation()
            } else {
                pendingRecordingCallback = startSpeechEvaluation
                requestAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }

        audioCard.addView(tvAudioStatus)
        audioCard.addView(
            btnEvaluateSpeech,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        audioCard.addView(tvSyllableDetail)
        audioCard.addView(
            tvNoiseBanner,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(6)
            },
        )
        container.addView(audioCard)

        // Hanzi Stroke Tracing Pad Section (with BottomSheet drag lock + sequential multi-char progression)
        val targetWord = entry.term.simplified.trim().ifBlank { entry.term.simplified }
        val totalTraceChars = targetWord.length.coerceAtLeast(1)
        var traceCharIdx = 0

        val tvTraceTitle = TextView(ctx).apply {
            text = if (totalTraceChars > 1) {
                "✍️ Hanzi Stroke Tracing · Char 1/$totalTraceChars (${targetWord.take(1)} in $targetWord)"
            } else {
                "✍️ Hanzi Stroke Tracing Pad ($targetWord)"
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(14), 0, dp(4))
        }
        container.addView(tvTraceTitle)

        val canvasView = CanvasWritingView(ctx).apply {
            setBackgroundResource(featuredBgRes)
            setGuideText(targetWord.getOrNull(0)?.toString() ?: targetWord)
        }
        canvasView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    scrollRoot.requestDisallowInterceptTouchEvent(true)
                    sheet.behavior.isDraggable = false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    scrollRoot.requestDisallowInterceptTouchEvent(false)
                    sheet.behavior.isDraggable = true
                }
            }
            false
        }
        container.addView(
            canvasView,
            LinearLayout.LayoutParams(dp(230), dp(230)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(6)
            },
        )

        val traceFooter = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }

        val tvStrokeCounter = TextView(ctx).apply {
            text = "Strokes: 0"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val btnUndoTrace = MaterialButton(ctx).apply {
            text = "↩ Undo"
            isAllCaps = false
            setBackgroundColor(ContextCompat.getColor(ctx, R.color.hq_surface_high))
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                canvasView.undoLastStroke()
            }
        }

        val btnClearCanvas = MaterialButton(ctx).apply {
            text = "🧹 Clear"
            isAllCaps = false
            setBackgroundColor(ContextCompat.getColor(ctx, R.color.hq_surface_high))
            setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
            setOnClickListener {
                traceCharIdx = 0
                canvasView.setGuideText(targetWord.getOrNull(0)?.toString() ?: targetWord)
                canvasView.clear()
                tvTraceTitle.text = if (totalTraceChars > 1) {
                    "✍️ Hanzi Stroke Tracing · Char 1/$totalTraceChars (${targetWord.take(1)} in $targetWord)"
                } else {
                    "✍️ Hanzi Stroke Tracing Pad ($targetWord)"
                }
            }
        }

        var traceEvalJob: Job? = null
        canvasView.onStrokeCountChanged = { count ->
            tvStrokeCounter.text = "Strokes: $count"
            tvStrokeCounter.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    if (count > 0) R.color.hq_jade else R.color.hq_text_primary,
                ),
            )
        }
        canvasView.onStrokesChanged = { strokes ->
            traceEvalJob?.cancel()
            if (strokes.isEmpty()) {
                tvStrokeCounter.text = "Strokes: 0"
            } else {
                traceEvalJob = viewLifecycleOwner.lifecycleScope.launch {
                    delay(180L)
                    val entries = appContainer.hskJsonLoader.loadDictionaryEntries(null)
                    val result = HandwritingEngineRegistry.activeRecognizer.recognize(
                        strokes = strokes,
                        allEntries = entries,
                        limit = 5,
                    )
                    if (activePracticeSheet !== sheet) return@launch
                    val top = result.candidates.firstOrNull()
                    val expectedChar = targetWord.getOrNull(traceCharIdx)?.toString() ?: targetWord
                    val tradChar = entry.term.traditional?.trim()?.getOrNull(traceCharIdx)?.toString()
                    val accepted = setOfNotNull(expectedChar, tradChar)
                    val matched = result.candidates.take(3).any { it.hanzi in accepted }

                    if (matched && traceCharIdx + 1 < totalTraceChars) {
                        traceCharIdx += 1
                        val nextChar = targetWord.getOrNull(traceCharIdx)?.toString() ?: targetWord
                        tvStrokeCounter.text = "✅ Matched '$expectedChar'! Advancing to Char ${traceCharIdx + 1}/$totalTraceChars..."
                        tvStrokeCounter.setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
                        delay(550L)
                        if (activePracticeSheet === sheet) {
                            canvasView.setGuideText(nextChar)
                            canvasView.clear()
                            tvTraceTitle.text =
                                "✍️ Hanzi Stroke Tracing · Char ${traceCharIdx + 1}/$totalTraceChars ($nextChar in $targetWord)"
                        }
                    } else if (matched) {
                        tvStrokeCounter.text = if (totalTraceChars > 1) {
                            "🎉 Completed all $totalTraceChars chars of $targetWord!"
                        } else {
                            "✅ Matched $targetWord!"
                        }
                        tvStrokeCounter.setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
                    } else {
                        tvStrokeCounter.text = if (top != null) {
                            "Strokes: ${strokes.size} · AI reads: ${top.hanzi}"
                        } else {
                            "Strokes: ${strokes.size}"
                        }
                        tvStrokeCounter.setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                    }
                }
            }
        }

        traceFooter.addView(tvStrokeCounter)
        traceFooter.addView(btnUndoTrace)
        traceFooter.addView(btnClearCanvas)
        container.addView(traceFooter)

        sheet.setOnDismissListener {
            traceEvalJob?.cancel()
            speechEvalJob?.cancel()
            pcmAudioRecorder.cancel()
            if (activePracticeSheet === sheet) {
                activePracticeSheet = null
            }
        }

        sheet.setContentView(scrollRoot)
        sheet.show()
    }

    private fun buildHanziDisplay(entry: DictionaryEntry): String {
        val simp = entry.term.simplified
        val trad = entry.term.traditional
        return if (!trad.isNullOrBlank() && trad != simp) {
            "$simp / $trad"
        } else {
            simp
        }
    }

    private fun hasAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).toInt()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        searchJob?.cancel()
        handwritingJob?.cancel()
        activePracticeSheet?.dismiss()
        activePracticeSheet = null
        pcmAudioRecorder.cancel()
        com.faldo.hsk_quest.util.TtsHelper.stopAll(tts)
        tts?.shutdown()
        tts = null
        _binding = null
    }

    /**
     * RecyclerView Adapter rendering both:
     * - [VIEW_TYPE_DIVIDER]: Visual word-separator headers for multi-word sentence queries.
     * - [VIEW_TYPE_ENTRY]: Pleco-style HSK dictionary cards with TTS & stroke practice.
     */
    private inner class DictionaryAdapter :
        RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private var items: List<DictionaryListItem> = emptyList()

        fun submitList(newItems: List<DictionaryListItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun getItemViewType(position: Int): Int = when (items[position]) {
            is DictionaryListItem.WordDivider -> VIEW_TYPE_DIVIDER
            is DictionaryListItem.Entry -> VIEW_TYPE_ENTRY
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val ctx = parent.context
            return if (viewType == VIEW_TYPE_DIVIDER) {
                createDividerViewHolder(ctx)
            } else {
                createEntryViewHolder(ctx)
            }
        }

        private fun createDividerViewHolder(ctx: Context): DividerViewHolder {
            val wrapper = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(6)
                    bottomMargin = dp(6)
                }
            }

            val topRule = View(ctx).apply {
                setBackgroundColor(ContextCompat.getColor(ctx, R.color.hq_stroke_gold))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(1),
                ).apply {
                    bottomMargin = dp(8)
                }
            }

            val headerBar = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card))
                setPadding(dp(12), dp(7), dp(12), dp(7))
            }

            val tvSegmentLabel = TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvPrimaryMatch = TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
                typeface = Typeface.DEFAULT_BOLD
            }

            headerBar.addView(tvSegmentLabel)
            headerBar.addView(tvPrimaryMatch)

            wrapper.addView(topRule)
            wrapper.addView(headerBar)

            return DividerViewHolder(
                root = wrapper,
                topRule = topRule,
                tvSegmentLabel = tvSegmentLabel,
                tvPrimaryMatch = tvPrimaryMatch,
            )
        }

        private fun createEntryViewHolder(ctx: Context): EntryViewHolder {
            val cardRaisedBg = ctx.resolveAttrRes(R.attr.hqCardRaisedBg, R.drawable.bg_card_raised)
            val cardBg = ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card)
            val statPillBg = ctx.resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(cardRaisedBg)
                val padH = dp(14)
                val padV = dp(12)
                setPadding(padH, padV, padH, padV)
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    bottomMargin = dp(8)
                }
                attachSpringPress(appContainer.engineSettingsManager)
            }

            // Left Column: Large Hanzi + HSK Badge
            val leftCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                minimumWidth = dp(76)
                setPadding(0, 0, dp(10), 0)
            }

            val tvHanzi = TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }

            val tvLevelBadge = TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_secondary))
                setBackgroundResource(statPillBg)
                setPadding(dp(7), dp(2), dp(7), dp(2))
                gravity = Gravity.CENTER
            }

            leftCol.addView(tvHanzi)
            leftCol.addView(
                tvLevelBadge,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(4)
                },
            )

            // Middle Column: Pinyin + Part of Speech + English Definition
            val midCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvPinyinPos = TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
                typeface = Typeface.DEFAULT_BOLD
            }

            val tvEnglish = TextView(ctx).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_text_primary))
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(3), 0, 0)
            }

            midCol.addView(tvPinyinPos)
            midCol.addView(tvEnglish)

            // Right Column: TTS Button + Practice Hint
            val rightCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(8), 0, 0, 0)
            }

            val btnSpeak = TextView(ctx).apply {
                text = "🔊"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                gravity = Gravity.CENTER
                setBackgroundResource(cardBg)
                setPadding(dp(10), dp(6), dp(10), dp(6))
            }

            val tvPracticeHint = TextView(ctx).apply {
                text = "✍️ Practice"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                typeface = Typeface.DEFAULT_BOLD
                setPadding(0, dp(4), 0, 0)
            }

            rightCol.addView(btnSpeak)
            rightCol.addView(tvPracticeHint)

            card.addView(leftCol)
            card.addView(midCol)
            card.addView(rightCol)

            return EntryViewHolder(
                root = card,
                tvHanzi = tvHanzi,
                tvLevelBadge = tvLevelBadge,
                tvPinyinPos = tvPinyinPos,
                tvEnglish = tvEnglish,
                btnSpeak = btnSpeak,
            )
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = items[position]) {
                is DictionaryListItem.WordDivider -> (holder as DividerViewHolder).bind(item)
                is DictionaryListItem.Entry -> (holder as EntryViewHolder).bind(item.entry)
            }
        }

        override fun getItemCount(): Int = items.size

        inner class DividerViewHolder(
            root: View,
            private val topRule: View,
            private val tvSegmentLabel: TextView,
            private val tvPrimaryMatch: TextView,
        ) : RecyclerView.ViewHolder(root) {

            fun bind(divider: DictionaryListItem.WordDivider) {
                topRule.visibility = if (divider.segmentIndex > 1) View.VISIBLE else View.GONE
                tvSegmentLabel.text =
                    "━━ Word ${divider.segmentIndex}/${divider.totalSegments}: \"${divider.rawToken}\""
                val shortGloss = divider.primaryEnglish.split(";", ",", "/").firstOrNull()?.trim().orEmpty()
                tvPrimaryMatch.text =
                    "→ ${divider.primaryHanzi} (${divider.primaryPinyin} · $shortGloss)"
            }
        }

        inner class EntryViewHolder(
            private val root: View,
            private val tvHanzi: TextView,
            private val tvLevelBadge: TextView,
            private val tvPinyinPos: TextView,
            private val tvEnglish: TextView,
            private val btnSpeak: TextView,
        ) : RecyclerView.ViewHolder(root) {

            fun bind(entry: DictionaryEntry) {
                val term = entry.term
                val toneEnabled = appContainer.engineSettingsManager.toneColorsEnabled.value
                val hanziString = if (!term.traditional.isNullOrBlank() && term.traditional != term.simplified) {
                    "${term.simplified}\n/${term.traditional}"
                } else {
                    term.simplified
                }
                tvHanzi.text = MandarinToneColorizer.colorizeHanzi(hanziString, term.pinyin, toneEnabled)
                tvLevelBadge.text = entry.levelLabel

                val posSuffix = if (!term.partOfSpeech.isNullOrBlank()) {
                    "  [${term.partOfSpeech}]"
                } else {
                    ""
                }
                val pinyinFull = "${term.pinyin}$posSuffix"
                tvPinyinPos.text = MandarinToneColorizer.colorizePinyin(pinyinFull, toneEnabled)
                tvEnglish.text = term.english

                btnSpeak.setOnClickListener {
                    speakMandarin(term.simplified)
                }

                root.setOnClickListener {
                    showWordPracticeSheet(entry)
                }
            }
        }
    }

    companion object {
        private const val VIEW_TYPE_DIVIDER = 0
        private const val VIEW_TYPE_ENTRY = 1
    }
}
