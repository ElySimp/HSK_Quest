package com.faldo.hsk_quest.ui.ocr

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.local.DictionaryEntry
import com.faldo.hsk_quest.databinding.FragmentCameraOcrBinding
import com.faldo.hsk_quest.engine.CameraOcrResult
import com.faldo.hsk_quest.engine.OcrBoxRect
import com.faldo.hsk_quest.engine.OcrCharBox
import com.faldo.hsk_quest.engine.OcrPolarityMode
import com.faldo.hsk_quest.engine.OcrWordSegmenter
import com.faldo.hsk_quest.ui.practice.HanziCandidate
import com.faldo.hsk_quest.ui.theme.ModernMotion.attachSpringPress
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrColor
import com.faldo.hsk_quest.ui.theme.ThemeTokens.resolveAttrRes
import com.faldo.hsk_quest.util.HapticHelper
import com.faldo.hsk_quest.util.MandarinToneColorizer
import com.faldo.hsk_quest.util.TtsHelper
import com.faldo.hsk_quest.util.appContainer
import com.faldo.hsk_quest.util.showHqToast
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pleco & Google Lens style Camera OCR scanner powered by Google ML Kit Chinese Text Recognition.
 * Supports:
 * - Real-time Auto word-level bounding boxes with Option A anti-jump stability & auto-freeze on read.
 * - Single-character precision square mode with live character bounding box feedback.
 * - Interactive Google Lens Snapshot mode displaying tone-colored Pinyin underneath every Hanzi word.
 */
class CameraOcrFragment : Fragment() {

    private var _binding: FragmentCameraOcrBinding? = null
    private val binding get() = _binding!!

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var analysisExecutor: ExecutorService? = null
    private var textRecognizer: TextRecognizer? = null

    @Volatile
    private var cachedEntries: List<DictionaryEntry> = emptyList()

    @Volatile
    private var entriesBySimplified: Map<String, DictionaryEntry> = emptyMap()

    @Volatile
    private var entriesByTraditional: Map<String, DictionaryEntry> = emptyMap()

    private var tts: TextToSpeech? = null
    private var isTtsReady: Boolean = false

    private enum class ActiveOcrMode {
        AUTO_BOX,
        SINGLE,
    }

    @Volatile
    private var activeMode: ActiveOcrMode = ActiveOcrMode.AUTO_BOX

    @Volatile
    private var polarityMode: OcrPolarityMode = OcrPolarityMode.DARK_INK_ON_LIGHT

    @Volatile
    private var isFrozen: Boolean = false

    @Volatile
    private var isLensMode: Boolean = false

    private val isCapturingLensSnapshot = AtomicBoolean(false)

    private var isTorchOn: Boolean = false
    private var isPermissionPermanentlyDenied: Boolean = false
    private var boxSizeStep: Int = 1 // 0 = S, 1 = M, 2 = L
    private var activeDetectedText: String = ""
    private var activeDetectedPinyin: String = ""
    private var activeFullLineText: String = ""
    private var lastNonEmptyDetectionMs: Long = 0L

    // Option A stability state for Auto word mode
    private var lastAutoSelectedHanzi: String = ""
    private var lastAutoSelectedCx: Float = -1f
    private var lastAutoSelectedCy: Float = -1f
    private var lastAutoChangeMs: Long = 0L
    private var pendingSwitchHanzi: String = ""
    private var pendingSwitchStreak: Int = 0
    private var lastAutoBoxes: List<DetectedOcrBox> = emptyList()
    private var lastAutoBoxesMs: Long = 0L

    // Google Lens Snapshot state
    private var lensBitmap: Bitmap? = null
    private var lensWords: List<DetectedOcrBox> = emptyList()
    private var lensAllLines: List<String> = emptyList()
    private var showLensPinyinBelow: Boolean = true

    private val isAnalyzing = AtomicBoolean(false)
    private var lastAnalysisMs: Long = 0L

    private val requestCameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                isPermissionPermanentlyDenied = false
                binding.layoutOcrPermissionDenied.visibility = View.GONE
                startCamera()
            } else {
                binding.layoutOcrPermissionDenied.visibility = View.VISIBLE
                isPermissionPermanentlyDenied = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                binding.btnGrantCameraPermission.text = if (isPermissionPermanentlyDenied) {
                    getString(R.string.ocr_perm_settings)
                } else {
                    getString(R.string.ocr_perm_enable)
                }
                showHqToast(getString(R.string.ocr_perm_toast))
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        val layoutRes = if (requireContext().isModernTheme()) {
            R.layout.fragment_camera_ocr_modern
        } else {
            R.layout.fragment_camera_ocr
        }
        val view = inflater.inflate(layoutRes, container, false)
        _binding = FragmentCameraOcrBinding.bind(view)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        analysisExecutor = Executors.newSingleThreadExecutor()
        textRecognizer = runCatching {
            TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        }.onFailure { err ->
            showHqToast("OCR engine failed to initialize: ${err.localizedMessage ?: err.javaClass.simpleName}")
        }.getOrNull()
        initTextToSpeech()
        setupControls()
        observeSettings()

        viewLifecycleOwner.lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching { appContainer.hskJsonLoader.loadDictionaryEntries(null) }
                    .getOrDefault(emptyList())
            }
            val simpMap = HashMap<String, DictionaryEntry>(loaded.size)
            val tradMap = HashMap<String, DictionaryEntry>(loaded.size)
            withContext(Dispatchers.Default) {
                for (entry in loaded) {
                    simpMap.putIfAbsent(entry.term.simplified, entry)
                    val trad = entry.term.traditional?.trim().orEmpty()
                    if (trad.isNotEmpty()) {
                        tradMap.putIfAbsent(trad, entry)
                    }
                }
            }
            cachedEntries = loaded
            entriesBySimplified = simpMap
            entriesByTraditional = tradMap
        }

        ensureCameraPermissionAndStart()
    }

    private fun observeSettings() {
        val settings = appContainer.engineSettingsManager
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    settings.toneColorsEnabled.collect { enabled ->
                        binding.ocrOverlayView.setToneColorsEnabled(enabled)
                        binding.lensPhotoOverlay.setToneColorsEnabled(enabled)
                        if (activeDetectedText.isNotEmpty()) {
                            refreshToneColoredDisplay()
                        }
                    }
                }
                launch {
                    settings.reducedMotionEnabled.collect { reduced ->
                        binding.ocrOverlayView.setReducedMotion(reduced)
                    }
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupControls() {
        val settings = appContainer.engineSettingsManager
        listOf(
            binding.btnOcrBack,
            binding.btnGrantCameraPermission,
            binding.btnModeAuto,
            binding.btnModeSingle,
            binding.btnOcrSnapLens,
            binding.btnLensRetake,
            binding.btnLensTogglePinyin,
            binding.btnLensCopyAll,
            binding.btnOcrPolarity,
            binding.btnOcrTorch,
            binding.btnRoiSize,
            binding.btnOcrFreeze,
            binding.btnOcrSpeak,
            binding.btnOcrOpenDict,
            binding.btnOcrSearchLine,
        ).forEach { it.attachSpringPress(settings) }

        binding.btnOcrBack.setOnClickListener {
            findNavController().navigateUp()
        }

        binding.btnGrantCameraPermission.setOnClickListener {
            if (isPermissionPermanentlyDenied &&
                ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
            ) {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", requireContext().packageName, null),
                )
                startActivity(intent)
            } else {
                requestCameraPermission.launch(Manifest.permission.CAMERA)
            }
        }

        binding.btnModeAuto.setOnClickListener {
            applyActiveMode(ActiveOcrMode.AUTO_BOX)
        }

        binding.btnModeSingle.setOnClickListener {
            applyActiveMode(ActiveOcrMode.SINGLE)
        }

        binding.ocrOverlayView.onBoxTapped = { tapped ->
            handleTappedLiveWordBox(tapped)
        }

        binding.lensPhotoOverlay.onWordTapped = { tapped ->
            handleTappedLensWord(tapped)
        }

        binding.btnOcrSnapLens.setOnClickListener {
            HapticHelper.light(it, appContainer.engineSettingsManager)
            if (boundCamera == null) {
                showHqToast("Camera is not ready yet.")
                return@setOnClickListener
            }
            if (textRecognizer == null) {
                showHqToast("OCR engine is unavailable.")
                return@setOnClickListener
            }
            binding.btnOcrSnapLens.isEnabled = false
            binding.btnOcrSnapLens.alpha = 0.6f
            isCapturingLensSnapshot.set(true)
        }

        binding.btnLensRetake.setOnClickListener {
            HapticHelper.light(it, appContainer.engineSettingsManager)
            exitLensSnapshotMode()
        }

        binding.btnLensTogglePinyin.setOnClickListener {
            showLensPinyinBelow = !showLensPinyinBelow
            binding.lensPhotoOverlay.setShowPinyinBelow(showLensPinyinBelow)
            binding.btnLensTogglePinyin.text = if (showLensPinyinBelow) "Aa ON" else "Aa OFF"
            binding.btnLensTogglePinyin.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (showLensPinyinBelow) R.color.hq_jade else R.color.hq_text_secondary,
                ),
            )
        }

        binding.btnLensCopyAll.setOnClickListener {
            val fullText = lensAllLines.joinToString("\n").trim()
            if (fullText.isEmpty()) {
                showHqToast("No Chinese text found to copy.")
                return@setOnClickListener
            }
            val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Detected Chinese Text", fullText))
            showHqToast("Copied ${lensAllLines.size} line(s) to clipboard")
        }

        binding.btnOcrPolarity.setOnClickListener {
            val isModern = requireContext().isModernTheme()
            polarityMode = if (polarityMode == OcrPolarityMode.DARK_INK_ON_LIGHT) {
                OcrPolarityMode.LIGHT_INK_ON_DARK
            } else {
                OcrPolarityMode.DARK_INK_ON_LIGHT
            }
            binding.btnOcrPolarity.text = when {
                isModern && polarityMode == OcrPolarityMode.DARK_INK_ON_LIGHT -> "Dark Ink"
                isModern -> "Light Ink"
                polarityMode == OcrPolarityMode.DARK_INK_ON_LIGHT -> "🌓 Dark Ink"
                else -> "🌓 Light Ink"
            }
        }

        binding.btnOcrTorch.setOnClickListener {
            val cam = boundCamera ?: return@setOnClickListener
            if (!cam.cameraInfo.hasFlashUnit()) {
                Toast.makeText(requireContext(), "No flash unit available.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            isTorchOn = !isTorchOn
            cam.cameraControl.enableTorch(isTorchOn)
            val isModern = requireContext().isModernTheme()
            binding.btnOcrTorch.text = when {
                isModern && isTorchOn -> "Torch ON"
                isModern -> "Torch"
                isTorchOn -> "🔦 ON"
                else -> "🔦 OFF"
            }
            val ctx = requireContext()
            binding.btnOcrTorch.setBackgroundResource(
                if (isTorchOn) {
                    ctx.resolveAttrRes(R.attr.hqCardFeaturedBg, R.drawable.bg_card_gold_border)
                } else {
                    ctx.resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)
                },
            )
            binding.btnOcrTorch.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    when {
                        isTorchOn && isModern -> R.color.modern_accent_ivory
                        isTorchOn -> R.color.hq_gold
                        isModern -> R.color.modern_text_secondary
                        else -> R.color.hq_text_secondary
                    },
                ),
            )
        }

        binding.btnRoiSize.setOnClickListener {
            val isModern = requireContext().isModernTheme()
            boxSizeStep = (boxSizeStep + 1) % 3
            val (label, scale) = when (boxSizeStep) {
                0 -> (if (isModern) "Box: S" else "📐 Box: S") to 0.72f
                1 -> (if (isModern) "Box: M" else "📐 Box: M") to 1.00f
                else -> (if (isModern) "Box: L" else "📐 Box: L") to 1.28f
            }
            binding.btnRoiSize.text = label
            binding.ocrOverlayView.setBoxScale(scale)
        }

        binding.btnOcrFreeze.setOnClickListener {
            setFrozenState(!isFrozen, autoLocked = false)
        }

        // Option A: automatically pause live camera updates when user touches or scrolls the result card
        binding.scrollOcrResult.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                !isFrozen &&
                !isLensMode &&
                activeDetectedText.isNotEmpty()
            ) {
                setFrozenState(frozen = true, autoLocked = true)
            }
            false
        }

        binding.btnOcrSpeak.setOnClickListener {
            if (activeDetectedText.isNotEmpty()) {
                speakMandarin(activeDetectedText)
            }
        }

        binding.btnOcrOpenDict.setOnClickListener {
            val query = activeDetectedText.trim()
            if (query.isEmpty()) return@setOnClickListener
            openInDictionary(query)
        }

        binding.btnOcrSearchLine.setOnClickListener {
            val lineQuery = activeFullLineText.trim()
            if (lineQuery.isEmpty()) return@setOnClickListener
            openInDictionary(lineQuery)
        }

        applyActiveMode(ActiveOcrMode.AUTO_BOX)
        binding.btnOcrSpeak.isEnabled = false
        binding.btnOcrSpeak.alpha = 0.45f
    }

    private fun openInDictionary(query: String) {
        parentFragmentManager.setFragmentResult(
            RESULT_KEY_OCR,
            Bundle().apply { putString(EXTRA_DETECTED_HANZI, query) },
        )
        findNavController().navigateUp()
    }

    private fun setFrozenState(frozen: Boolean, autoLocked: Boolean) {
        val b = _binding ?: return
        val ctx = requireContext()
        val isModern = ctx.isModernTheme()
        isFrozen = frozen
        b.btnOcrFreeze.text = when {
            isModern && frozen -> "Live"
            isModern -> "Freeze"
            frozen -> "▶️ Live"
            else -> "⏸ Freeze"
        }
        b.btnOcrFreeze.setTextColor(
            ContextCompat.getColor(
                ctx,
                when {
                    frozen && isModern -> R.color.modern_accent_ivory
                    frozen -> R.color.hq_gold
                    isModern -> R.color.modern_jade
                    else -> R.color.hq_jade
                },
            ),
        )
        b.tvOcrLockBadge.visibility = if (frozen && !isLensMode) View.VISIBLE else View.GONE
        if (frozen && !isLensMode) {
            b.tvOcrLockBadge.text = when {
                isModern && autoLocked -> "Paused while reading · Tap Live to resume"
                isModern -> "Frozen · Tap Live to resume scanning"
                autoLocked -> "🔒 Paused while reading · Tap ▶️ Live to resume"
                else -> "⏸ Frozen · Tap ▶️ Live to resume scanning"
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val granted = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted && binding.layoutOcrPermissionDenied.visibility == View.VISIBLE) {
            binding.layoutOcrPermissionDenied.visibility = View.GONE
            startCamera()
        }
    }

    private fun applyActiveMode(mode: ActiveOcrMode) {
        activeMode = mode
        val isAuto = mode == ActiveOcrMode.AUTO_BOX
        val isSingle = mode == ActiveOcrMode.SINGLE

        binding.ocrOverlayView.setAutoBoxMode(isAuto)
        binding.btnRoiSize.visibility = if (isAuto) View.GONE else View.VISIBLE
        binding.cardOcrAiPreview.visibility = if (isAuto) View.GONE else View.VISIBLE

        if (isAuto) {
            resetAutoStabilityState()
            binding.ocrOverlayView.setSingleCharDetection(null, "")
        } else {
            lastAutoBoxes = emptyList()
        }

        val ctx = requireContext()
        val activeColor = if (ctx.isModernTheme()) {
            ctx.resolveAttrColor(R.attr.hqAccentColor)
        } else {
            ContextCompat.getColor(ctx, R.color.hq_gold)
        }
        val mutedColor = ContextCompat.getColor(ctx, R.color.hq_text_secondary)
        val activeBg = ctx.resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)
        val idleBg = ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card)

        binding.btnModeAuto.setBackgroundResource(if (isAuto) activeBg else idleBg)
        binding.btnModeAuto.setTextColor(if (isAuto) activeColor else mutedColor)

        binding.btnModeSingle.setBackgroundResource(if (isSingle) activeBg else idleBg)
        binding.btnModeSingle.setTextColor(if (isSingle) activeColor else mutedColor)
    }

    private fun resetAutoStabilityState() {
        lastAutoSelectedHanzi = ""
        lastAutoSelectedCx = -1f
        lastAutoSelectedCy = -1f
        lastAutoChangeMs = 0L
        pendingSwitchHanzi = ""
        pendingSwitchStreak = 0
    }

    private fun handleTappedLiveWordBox(tapped: DetectedOcrBox) {
        val b = _binding ?: return
        HapticHelper.light(b.ocrOverlayView, appContainer.engineSettingsManager)

        lastAutoSelectedHanzi = tapped.hanzi
        lastAutoSelectedCx = tapped.rect.centerX()
        lastAutoSelectedCy = tapped.rect.centerY()
        lastAutoChangeMs = System.currentTimeMillis()
        pendingSwitchHanzi = ""
        pendingSwitchStreak = 0

        val updatedBoxes = lastAutoBoxes.map { it.copy(isSelected = it.id == tapped.id) }
        lastAutoBoxes = updatedBoxes
        b.ocrOverlayView.setDetectedBoxes(updatedBoxes)

        setFrozenState(frozen = true, autoLocked = false)

        viewLifecycleOwner.lifecycleScope.launch {
            val resolved = withContext(Dispatchers.Default) {
                buildSingleSelectionOcrResult(
                    primaryText = tapped.hanzi,
                    extraLines = updatedBoxes.map { it.hanzi },
                    latencyMs = 1L,
                )
            }
            if (_binding != null) {
                activeFullLineText = tapped.lineText
                renderOcrResult(resolved)
            }
        }
    }

    private fun handleTappedLensWord(tapped: DetectedOcrBox) {
        val b = _binding ?: return
        HapticHelper.light(b.lensPhotoOverlay, appContainer.engineSettingsManager)
        b.lensPhotoOverlay.setSelectedWordId(tapped.id)
        activeFullLineText = tapped.lineText

        viewLifecycleOwner.lifecycleScope.launch {
            val resolved = withContext(Dispatchers.Default) {
                buildSingleSelectionOcrResult(
                    primaryText = tapped.hanzi,
                    extraLines = lensAllLines,
                    latencyMs = 1L,
                )
            }
            if (_binding != null && isLensMode) {
                renderOcrResult(resolved)
            }
        }
    }

    private fun ensureCameraPermissionAndStart() {
        val granted = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            binding.layoutOcrPermissionDenied.visibility = View.GONE
            startCamera()
        } else {
            binding.layoutOcrPermissionDenied.visibility = View.VISIBLE
            requestCameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val ctx = requireContext()
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            val b = _binding ?: return@addListener
            val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
            cameraProvider = provider

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = b.previewViewOcr.surfaceProvider
            }

            val analyzer = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            val executor = analysisExecutor ?: return@addListener
            analyzer.setAnalyzer(executor) { imageProxy ->
                val recognizer = textRecognizer
                val currentBinding = _binding
                val snapRequested = isCapturingLensSnapshot.compareAndSet(true, false)

                if (recognizer == null || currentBinding == null) {
                    imageProxy.close()
                    if (snapRequested) {
                        activity?.runOnUiThread {
                            val bNow = _binding ?: return@runOnUiThread
                            bNow.btnOcrSnapLens.isEnabled = true
                            bNow.btnOcrSnapLens.alpha = 1.0f
                        }
                    }
                    return@setAnalyzer
                }

                if (snapRequested) {
                    val pvW = currentBinding.previewViewOcr.width
                    val pvH = currentBinding.previewViewOcr.height
                    val polaritySnapshot = polarityMode
                    val snapBmp = try {
                        extractVisibleFrameBitmap(
                            imageProxy = imageProxy,
                            previewWidth = pvW,
                            previewHeight = pvH,
                            polarity = polaritySnapshot,
                            maxSidePx = MAX_LENS_ANALYSIS_PX,
                        )
                    } finally {
                        imageProxy.close()
                    }
                    if (snapBmp == null) {
                        activity?.runOnUiThread {
                            val bNow = _binding ?: return@runOnUiThread
                            bNow.btnOcrSnapLens.isEnabled = true
                            bNow.btnOcrSnapLens.alpha = 1.0f
                            showHqToast("Could not capture frame. Try again.")
                        }
                        return@setAnalyzer
                    }
                    processLensSnapshotBitmap(recognizer, snapBmp)
                    return@setAnalyzer
                }

                val now = System.currentTimeMillis()
                if (
                    isLensMode ||
                    isFrozen ||
                    (now - lastAnalysisMs) < ANALYSIS_INTERVAL_MS ||
                    !isAnalyzing.compareAndSet(false, true)
                ) {
                    imageProxy.close()
                    return@setAnalyzer
                }

                lastAnalysisMs = now
                val pvW = currentBinding.previewViewOcr.width
                val pvH = currentBinding.previewViewOcr.height
                val modeAtCapture = activeMode
                val polaritySnapshot = polarityMode

                val roiNorm = if (modeAtCapture == ActiveOcrMode.SINGLE) {
                    currentBinding.ocrOverlayView.getNormalizedRoi()
                } else {
                    null
                }
                val roiViewRect = if (modeAtCapture == ActiveOcrMode.SINGLE) {
                    currentBinding.ocrOverlayView.getRoiRectInView()
                } else {
                    null
                }

                val frameBitmap: Bitmap? = try {
                    if (modeAtCapture == ActiveOcrMode.AUTO_BOX) {
                        extractVisibleFrameBitmap(imageProxy, pvW, pvH, polaritySnapshot, MAX_AUTO_ANALYSIS_PX)
                    } else {
                        cropRoiBitmap(imageProxy, pvW, pvH, roiNorm!!, polaritySnapshot)
                    }
                } finally {
                    imageProxy.close()
                }

                if (frameBitmap == null) {
                    isAnalyzing.set(false)
                    return@setAnalyzer
                }

                val frameW = frameBitmap.width
                val frameH = frameBitmap.height
                val startNs = System.nanoTime()
                val inputImage = InputImage.fromBitmap(frameBitmap, 0)
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                        val fragView = view
                        if (fragView == null || _binding == null) {
                            frameBitmap.recycle()
                            isAnalyzing.set(false)
                            return@addOnSuccessListener
                        }
                        if (modeAtCapture == ActiveOcrMode.AUTO_BOX) {
                            frameBitmap.recycle()
                            viewLifecycleOwner.lifecycleScope.launch {
                                try {
                                    val autoOutcome = withContext(Dispatchers.Default) {
                                        buildAutoBoxOcrResult(
                                            visionText = visionText,
                                            frameW = frameW,
                                            frameH = frameH,
                                            pvW = pvW,
                                            pvH = pvH,
                                            latencyMs = latencyMs,
                                        )
                                    }
                                    if (!isFrozen && !isLensMode && _binding != null && activeMode == ActiveOcrMode.AUTO_BOX) {
                                        applyAutoBoxOutcome(autoOutcome)
                                    }
                                } finally {
                                    isAnalyzing.set(false)
                                }
                            }
                        } else {
                            viewLifecycleOwner.lifecycleScope.launch {
                                var deliveredToView = false
                                try {
                                    val (result, mappedCharBox) = withContext(Dispatchers.Default) {
                                        buildSingleCharRoiResult(
                                            visionText = visionText,
                                            roiW = frameW,
                                            roiH = frameH,
                                            roiViewRect = roiViewRect,
                                            latencyMs = latencyMs,
                                            previewBitmap = frameBitmap,
                                        )
                                    }
                                    if (!isFrozen && !isLensMode && _binding != null && activeMode == ActiveOcrMode.SINGLE) {
                                        _binding?.ocrOverlayView?.setSingleCharDetection(
                                            mappedCharBox,
                                            if (result.hasSignal) result.pinyin else "",
                                        )
                                        activeFullLineText = ""
                                        deliveredToView = true
                                        renderOcrResult(result)
                                    }
                                } finally {
                                    if (!deliveredToView && !frameBitmap.isRecycled) {
                                        frameBitmap.recycle()
                                    }
                                    isAnalyzing.set(false)
                                }
                            }
                        }
                    }
                    .addOnFailureListener {
                        frameBitmap.recycle()
                        isAnalyzing.set(false)
                    }
                    .addOnCanceledListener {
                        frameBitmap.recycle()
                        isAnalyzing.set(false)
                    }
            }

            runCatching {
                provider.unbindAll()
                boundCamera = provider.bindToLifecycle(
                    viewLifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analyzer,
                )
            }.onFailure {
                Toast.makeText(ctx, "Failed to start camera preview.", Toast.LENGTH_SHORT).show()
            }
        }, ContextCompat.getMainExecutor(ctx))
    }

    private fun processLensSnapshotBitmap(recognizer: TextRecognizer, snapBmp: Bitmap) {
        val startNs = System.nanoTime()
        val inputImage = InputImage.fromBitmap(snapBmp, 0)
        recognizer.process(inputImage)
            .addOnSuccessListener { visionText ->
                val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                if (view == null || _binding == null) {
                    snapBmp.recycle()
                    return@addOnSuccessListener
                }
                viewLifecycleOwner.lifecycleScope.launch {
                    val outcome = withContext(Dispatchers.Default) {
                        extractWordBoxesFromVisionText(
                            visionText = visionText,
                            scaleX = 1f,
                            scaleY = 1f,
                            maxX = snapBmp.width.toFloat(),
                            maxY = snapBmp.height.toFloat(),
                            padPx = 6f,
                            centerX = snapBmp.width / 2.0,
                            centerY = snapBmp.height / 2.0,
                            maxWords = 48,
                        )
                    }
                    enterLensSnapshotMode(snapBmp, outcome.words, outcome.lines, latencyMs)
                }
            }
            .addOnFailureListener {
                snapBmp.recycle()
                if (view == null || _binding == null) return@addOnFailureListener
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
                    _binding?.btnOcrSnapLens?.apply {
                        isEnabled = true
                        alpha = 1.0f
                    }
                    showHqToast("Could not analyze snapshot.")
                }
            }
            .addOnCanceledListener {
                snapBmp.recycle()
                if (view == null || _binding == null) return@addOnCanceledListener
                _binding?.btnOcrSnapLens?.apply {
                    isEnabled = true
                    alpha = 1.0f
                }
            }
    }

    private suspend fun enterLensSnapshotMode(
        bmp: Bitmap,
        words: List<WordCandidate>,
        lines: List<String>,
        latencyMs: Long,
    ) {
        val b = _binding ?: run {
            bmp.recycle()
            return
        }
        lensBitmap?.let { if (it !== bmp && !it.isRecycled) it.recycle() }
        lensBitmap = bmp
        isLensMode = true
        lensAllLines = lines

        val initialSelected = words.firstOrNull()
        val overlayBoxes = words.mapIndexed { idx, w ->
            DetectedOcrBox(
                id = "lens_${idx}_${w.hanzi}",
                rect = w.rect,
                hanzi = w.hanzi,
                pinyin = w.pinyin,
                isSelected = (w === initialSelected),
                tones = w.tones,
                lineText = w.lineText,
            )
        }
        lensWords = overlayBoxes

        b.btnOcrSnapLens.isEnabled = true
        b.btnOcrSnapLens.alpha = 1.0f
        b.btnOcrSnapLens.visibility = View.GONE
        b.ocrOverlayView.visibility = View.GONE
        b.layoutLiveHud.visibility = View.GONE
        b.layoutOcrControlsRow.visibility = View.GONE
        b.cardOcrAiPreview.visibility = View.GONE
        b.tvOcrLockBadge.visibility = View.GONE

        b.layoutLensHud.visibility = View.VISIBLE
        b.lensPhotoOverlay.visibility = View.VISIBLE
        b.lensPhotoOverlay.setShowPinyinBelow(showLensPinyinBelow)
        b.lensPhotoOverlay.setToneColorsEnabled(appContainer.engineSettingsManager.toneColorsEnabled.value)
        b.lensPhotoOverlay.setPhotoAndWords(
            bitmap = bmp,
            words = overlayBoxes,
            selectedId = overlayBoxes.firstOrNull { it.isSelected }?.id,
        )

        if (initialSelected != null) {
            activeFullLineText = initialSelected.lineText
            val resolved = withContext(Dispatchers.Default) {
                buildSingleSelectionOcrResult(
                    primaryText = initialSelected.hanzi,
                    extraLines = lines,
                    latencyMs = latencyMs,
                )
            }
            if (_binding != null && isLensMode) {
                renderOcrResult(resolved)
            }
        } else {
            activeFullLineText = ""
            renderOcrResult(
                CameraOcrResult(
                    hasSignal = false,
                    detectedText = "",
                    pinyin = "",
                    english = "",
                    hskLevelLabel = null,
                    confidence = 0f,
                    inferenceLatencyMs = latencyMs,
                    slotCount = 0,
                    alternatives = emptyList(),
                    matchedEntry = null,
                    previewBitmap = null,
                ),
            )
            b.tvOcrPinyin.text = "No Chinese text found in snapshot"
            b.tvOcrEnglish.text = "Tap ✕ Retake to frame clearly with better lighting."
        }
    }

    private fun exitLensSnapshotMode() {
        val b = _binding ?: return
        isLensMode = false
        b.lensPhotoOverlay.clearSnapshot()
        lensBitmap?.let { if (!it.isRecycled) it.recycle() }
        lensBitmap = null
        lensWords = emptyList()
        lensAllLines = emptyList()
        activeFullLineText = ""

        b.layoutLensHud.visibility = View.GONE
        b.lensPhotoOverlay.visibility = View.GONE
        b.ocrOverlayView.visibility = View.VISIBLE
        b.layoutLiveHud.visibility = View.VISIBLE
        b.layoutOcrControlsRow.visibility = View.VISIBLE
        b.btnOcrSnapLens.visibility = View.VISIBLE
        b.btnOcrSearchLine.visibility = View.GONE
        if (activeMode == ActiveOcrMode.SINGLE) {
            b.cardOcrAiPreview.visibility = View.VISIBLE
        }
        setFrozenState(frozen = false, autoLocked = false)
        resetAutoStabilityState()
    }

    private data class WordCandidate(
        val id: String,
        val rect: RectF,
        val hanzi: String,
        val pinyin: String,
        val tones: List<Int>,
        val lineText: String,
        val distToCenter: Double,
        val entry: DictionaryEntry?,
    )

    private data class WordExtractionOutcome(
        val words: List<WordCandidate>,
        val lines: List<String>,
    )

    private data class AutoBoxOutcome(
        val candidates: List<WordCandidate>,
        val lines: List<String>,
        val latencyMs: Long,
    )

    /**
     * Converts CameraX ImageProxy to an upright Bitmap matching the PreviewView FILL_CENTER
     * visible area and downscales its longest edge to [maxSidePx].
     */
    private fun extractVisibleFrameBitmap(
        imageProxy: ImageProxy,
        previewWidth: Int,
        previewHeight: Int,
        polarity: OcrPolarityMode,
        maxSidePx: Int,
    ): Bitmap? {
        if (previewWidth <= 0 || previewHeight <= 0) return null
        val upright = imageProxyToUprightBitmap(imageProxy) ?: return null

        val uprightW = upright.width.toFloat()
        val uprightH = upright.height.toFloat()
        val scale = max(previewWidth / uprightW, previewHeight / uprightH)
        val visW = previewWidth / scale
        val visH = previewHeight / scale
        val visLeft = (uprightW - visW) / 2f
        val visTop = (uprightH - visH) / 2f

        val left = visLeft.roundToInt().coerceIn(0, upright.width - 2)
        val right = (visLeft + visW).roundToInt().coerceIn(left + 2, upright.width)
        val top = visTop.roundToInt().coerceIn(0, upright.height - 2)
        val bottom = (visTop + visH).roundToInt().coerceIn(top + 2, upright.height)
        val cropW = (right - left).coerceAtLeast(32)
        val cropH = (bottom - top).coerceAtLeast(32)
        if (left + cropW > upright.width || top + cropH > upright.height) {
            upright.recycle()
            return null
        }

        val visibleBmp = Bitmap.createBitmap(upright, left, top, cropW, cropH)
        if (visibleBmp !== upright) upright.recycle()

        val longest = max(visibleBmp.width, visibleBmp.height)
        val scaledBmp = if (longest > maxSidePx && maxSidePx > 0) {
            val ratio = maxSidePx.toFloat() / longest.toFloat()
            val targetW = (visibleBmp.width * ratio).roundToInt().coerceAtLeast(32)
            val targetH = (visibleBmp.height * ratio).roundToInt().coerceAtLeast(32)
            val resized = Bitmap.createScaledBitmap(visibleBmp, targetW, targetH, true)
            if (resized !== visibleBmp) visibleBmp.recycle()
            resized
        } else {
            visibleBmp
        }

        return applyPolarityIfNeeded(scaledBmp, polarity)
    }

    /**
     * Converts the CameraX ImageProxy to an upright Bitmap and extracts the exact
     * PreviewView FILL_CENTER sub-region matching [roiNorm].
     */
    private fun cropRoiBitmap(
        imageProxy: ImageProxy,
        previewWidth: Int,
        previewHeight: Int,
        roiNorm: RectF,
        polarity: OcrPolarityMode,
    ): Bitmap? {
        if (previewWidth <= 0 || previewHeight <= 0) return null
        val upright = imageProxyToUprightBitmap(imageProxy) ?: return null

        val uprightW = upright.width.toFloat()
        val uprightH = upright.height.toFloat()
        val scale = max(previewWidth / uprightW, previewHeight / uprightH)
        val visW = previewWidth / scale
        val visH = previewHeight / scale
        val visLeft = (uprightW - visW) / 2f
        val visTop = (uprightH - visH) / 2f

        val left = (visLeft + roiNorm.left * visW).roundToInt().coerceIn(0, upright.width - 2)
        val right = (visLeft + roiNorm.right * visW).roundToInt().coerceIn(left + 2, upright.width)
        val top = (visTop + roiNorm.top * visH).roundToInt().coerceIn(0, upright.height - 2)
        val bottom = (visTop + roiNorm.bottom * visH).roundToInt().coerceIn(top + 2, upright.height)
        val cropW = (right - left).coerceAtLeast(32)
        val cropH = (bottom - top).coerceAtLeast(32)
        if (left + cropW > upright.width || top + cropH > upright.height) {
            upright.recycle()
            return null
        }

        val cropped = Bitmap.createBitmap(upright, left, top, cropW, cropH)
        if (cropped !== upright) upright.recycle()
        return applyPolarityIfNeeded(cropped, polarity)
    }

    private fun imageProxyToUprightBitmap(imageProxy: ImageProxy): Bitmap? {
        val raw = runCatching { imageProxy.toBitmap() }.getOrNull() ?: return null
        val rot = ((imageProxy.imageInfo.rotationDegrees % 360) + 360) % 360
        return if (rot != 0) {
            val matrix = Matrix().apply { postRotate(rot.toFloat()) }
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated !== raw) raw.recycle()
            rotated
        } else {
            raw
        }
    }

    private fun applyPolarityIfNeeded(source: Bitmap, polarity: OcrPolarityMode): Bitmap {
        if (polarity == OcrPolarityMode.DARK_INK_ON_LIGHT) {
            return source
        }
        val inverted = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(inverted)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(INVERT_COLOR_MATRIX)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        source.recycle()
        return inverted
    }

    private fun extractWordBoxesFromVisionText(
        visionText: Text,
        scaleX: Float,
        scaleY: Float,
        maxX: Float,
        maxY: Float,
        padPx: Float,
        centerX: Double,
        centerY: Double,
        maxWords: Int,
    ): WordExtractionOutcome {
        val wordList = ArrayList<WordCandidate>()
        val lineTexts = ArrayList<String>()

        for ((lineIdx, line) in visionText.textBlocks.flatMap { it.lines }.withIndex()) {
            val lineChars = ArrayList<OcrCharBox>()
            for (element in line.elements) {
                val elemClean = element.text.filter { isCjkChar(it) }
                if (elemClean.isEmpty()) continue

                val symbols = runCatching { element.symbols }.getOrNull().orEmpty()
                val symbolCjk = symbols.mapNotNull { sym ->
                    val ch = sym.text.firstOrNull { isCjkChar(it) } ?: return@mapNotNull null
                    val b = sym.boundingBox ?: return@mapNotNull null
                    OcrCharBox(ch, toScaledRect(b, scaleX, scaleY, maxX, maxY))
                }

                if (symbolCjk.size == elemClean.length && symbolCjk.isNotEmpty()) {
                    lineChars.addAll(symbolCjk)
                } else {
                    val elemRect = element.boundingBox ?: line.boundingBox ?: continue
                    lineChars.addAll(
                        OcrWordSegmenter.splitBoundsProportionally(
                            chars = elemClean,
                            rect = toScaledRect(elemRect, scaleX, scaleY, maxX, maxY),
                        ),
                    )
                }
            }

            if (lineChars.isEmpty()) {
                val lineClean = line.text.filter { isCjkChar(it) }
                val lBox = line.boundingBox
                if (lineClean.isNotEmpty() && lBox != null) {
                    lineChars.addAll(
                        OcrWordSegmenter.splitBoundsProportionally(
                            chars = lineClean,
                            rect = toScaledRect(lBox, scaleX, scaleY, maxX, maxY),
                        ),
                    )
                }
            }

            if (lineChars.isEmpty()) continue
            val fullLine = lineChars.joinToString("") { it.char.toString() }
            lineTexts.add(fullLine)

            val segmented = OcrWordSegmenter.segmentLine(lineChars) { token -> lookupEntry(token) }
            for ((wordIdx, word) in segmented.withIndex()) {
                val padded = RectF(
                    (word.rect.left - padPx).coerceIn(0f, maxX),
                    (word.rect.top - padPx).coerceIn(0f, maxY),
                    (word.rect.right + padPx).coerceIn(0f, maxX),
                    (word.rect.bottom + padPx).coerceIn(0f, maxY),
                )
                if (padded.width() < 6f || padded.height() < 6f) continue
                val dist = hypot(padded.centerX() - centerX, padded.centerY() - centerY)
                wordList.add(
                    WordCandidate(
                        id = "${lineIdx}_${wordIdx}_${word.hanzi}",
                        rect = padded,
                        hanzi = word.hanzi,
                        pinyin = word.pinyin,
                        tones = word.tones,
                        lineText = word.lineText,
                        distToCenter = dist,
                        entry = word.entry,
                    ),
                )
            }
        }

        val sorted = wordList.sortedBy { it.distToCenter }.take(maxWords)
        return WordExtractionOutcome(words = sorted, lines = lineTexts)
    }

    private fun toScaledRect(
        src: Rect,
        sx: Float,
        sy: Float,
        maxX: Float,
        maxY: Float,
    ): OcrBoxRect {
        return OcrBoxRect(
            left = (src.left * sx).coerceIn(0f, maxX),
            top = (src.top * sy).coerceIn(0f, maxY),
            right = (src.right * sx).coerceIn(0f, maxX),
            bottom = (src.bottom * sy).coerceIn(0f, maxY),
        )
    }

    private fun buildAutoBoxOcrResult(
        visionText: Text,
        frameW: Int,
        frameH: Int,
        pvW: Int,
        pvH: Int,
        latencyMs: Long,
    ): AutoBoxOutcome {
        if (frameW <= 0 || frameH <= 0 || pvW <= 0 || pvH <= 0) {
            return AutoBoxOutcome(emptyList(), emptyList(), latencyMs)
        }
        val outcome = extractWordBoxesFromVisionText(
            visionText = visionText,
            scaleX = pvW.toFloat() / frameW.toFloat(),
            scaleY = pvH.toFloat() / frameH.toFloat(),
            maxX = pvW.toFloat(),
            maxY = pvH.toFloat(),
            padPx = 4f * resources.displayMetrics.density,
            centerX = pvW / 2.0,
            centerY = pvH / 2.0,
            maxWords = 24,
        )
        return AutoBoxOutcome(outcome.words, outcome.lines, latencyMs)
    }

    private suspend fun applyAutoBoxOutcome(outcome: AutoBoxOutcome) {
        val b = _binding ?: return
        val now = System.currentTimeMillis()
        val cands = outcome.candidates
        if (cands.isEmpty()) {
            if (lastAutoBoxes.isNotEmpty() && (now - lastAutoBoxesMs) < BOX_RETENTION_MS) {
                return
            }
            lastAutoBoxes = emptyList()
            resetAutoStabilityState()
            activeFullLineText = ""
            b.ocrOverlayView.setDetectedBoxes(emptyList())
            renderOcrResult(
                CameraOcrResult(
                    hasSignal = false,
                    detectedText = "",
                    pinyin = "",
                    english = "",
                    hskLevelLabel = null,
                    confidence = 0f,
                    inferenceLatencyMs = outcome.latencyMs,
                    slotCount = 0,
                    alternatives = emptyList(),
                    matchedEntry = null,
                    previewBitmap = null,
                ),
            )
            return
        }

        val nearest = cands.first()
        val spatialTolPx = 38f * resources.displayMetrics.density
        val prevMatch = cands.firstOrNull { cand ->
            cand.hanzi == lastAutoSelectedHanzi && (
                lastAutoSelectedCx < 0f ||
                    hypot(
                        (cand.rect.centerX() - lastAutoSelectedCx).toDouble(),
                        (cand.rect.centerY() - lastAutoSelectedCy).toDouble(),
                    ) < spatialTolPx * 2.2
                )
        } ?: cands.firstOrNull { it.hanzi == lastAutoSelectedHanzi }

        val elapsedSinceChange = now - lastAutoChangeMs
        val chosen = when {
            prevMatch == null -> {
                pendingSwitchHanzi = ""
                pendingSwitchStreak = 0
                lastAutoChangeMs = now
                nearest
            }
            prevMatch.hanzi == nearest.hanzi -> {
                pendingSwitchHanzi = ""
                pendingSwitchStreak = 0
                prevMatch
            }
            nearest.distToCenter < prevMatch.distToCenter * 0.85 -> {
                if (pendingSwitchHanzi == nearest.hanzi) {
                    pendingSwitchStreak++
                } else {
                    pendingSwitchHanzi = nearest.hanzi
                    pendingSwitchStreak = 1
                }
                if (pendingSwitchStreak >= 2 && elapsedSinceChange >= MIN_AUTO_HOLD_MS) {
                    pendingSwitchHanzi = ""
                    pendingSwitchStreak = 0
                    lastAutoChangeMs = now
                    nearest
                } else {
                    prevMatch
                }
            }
            else -> {
                pendingSwitchHanzi = ""
                pendingSwitchStreak = 0
                prevMatch
            }
        }

        val changedWord = chosen.hanzi != lastAutoSelectedHanzi
        lastAutoSelectedHanzi = chosen.hanzi
        lastAutoSelectedCx = chosen.rect.centerX()
        lastAutoSelectedCy = chosen.rect.centerY()
        if (lastAutoChangeMs == 0L) lastAutoChangeMs = now
        lastAutoBoxesMs = now

        val overlayBoxes = cands.map { cand ->
            DetectedOcrBox(
                id = cand.id,
                rect = cand.rect,
                hanzi = cand.hanzi,
                pinyin = cand.pinyin,
                isSelected = cand.id == chosen.id,
                tones = cand.tones,
                lineText = cand.lineText,
            )
        }
        lastAutoBoxes = overlayBoxes
        b.ocrOverlayView.setDetectedBoxes(overlayBoxes)

        // Skip re-rendering the bottom panel every frame if the selected word hasn't changed
        if (!changedWord && activeDetectedText == chosen.hanzi) {
            return
        }

        activeFullLineText = chosen.lineText
        val resolvedResult = withContext(Dispatchers.Default) {
            buildSingleSelectionOcrResult(
                primaryText = chosen.hanzi,
                extraLines = outcome.lines,
                latencyMs = outcome.latencyMs,
            )
        }
        if (!isFrozen && !isLensMode && _binding != null && activeMode == ActiveOcrMode.AUTO_BOX) {
            renderOcrResult(resolvedResult)
        }
    }

    private suspend fun buildSingleCharRoiResult(
        visionText: Text,
        roiW: Int,
        roiH: Int,
        roiViewRect: RectF?,
        latencyMs: Long,
        previewBitmap: Bitmap,
    ): Pair<CameraOcrResult, RectF?> {
        val cx = roiW / 2f
        val cy = roiH / 2f

        val charInfos = ArrayList<Triple<String, RectF, Double>>()
        for (element in visionText.textBlocks.flatMap { it.lines }.flatMap { it.elements }) {
            val clean = element.text.filter { isCjkChar(it) }
            if (clean.isEmpty()) continue
            val symbols = runCatching { element.symbols }.getOrNull().orEmpty()
            val mappedSymbols = symbols.mapNotNull { sym ->
                val ch = sym.text.firstOrNull { isCjkChar(it) }?.toString() ?: return@mapNotNull null
                val box = sym.boundingBox ?: return@mapNotNull null
                val rect = RectF(box)
                val dist = hypot((rect.centerX() - cx).toDouble(), (rect.centerY() - cy).toDouble())
                Triple(ch, rect, dist)
            }
            if (mappedSymbols.isNotEmpty()) {
                charInfos.addAll(mappedSymbols)
            } else {
                val elemBox = element.boundingBox ?: continue
                val subBoxes = OcrWordSegmenter.splitBoundsProportionally(
                    chars = clean,
                    rect = OcrBoxRect(
                        elemBox.left.toFloat(),
                        elemBox.top.toFloat(),
                        elemBox.right.toFloat(),
                        elemBox.bottom.toFloat(),
                    ),
                )
                for (sub in subBoxes) {
                    val rect = RectF(sub.rect.left, sub.rect.top, sub.rect.right, sub.rect.bottom)
                    val dist = hypot((rect.centerX() - cx).toDouble(), (rect.centerY() - cy).toDouble())
                    charInfos.add(Triple(sub.char.toString(), rect, dist))
                }
            }
        }

        val sortedChars = charInfos.sortedBy { it.third }
        val chosen = sortedChars.firstOrNull()
        if (chosen == null) {
            val emptyRes = CameraOcrResult(
                hasSignal = false,
                detectedText = "",
                pinyin = "",
                english = "",
                hskLevelLabel = null,
                confidence = 0f,
                inferenceLatencyMs = latencyMs,
                slotCount = 0,
                alternatives = emptyList(),
                matchedEntry = null,
                previewBitmap = previewBitmap,
            )
            return emptyRes to null
        }

        val mappedViewBox = if (roiViewRect != null && roiW > 0 && roiH > 0) {
            val sx = roiViewRect.width() / roiW.toFloat()
            val sy = roiViewRect.height() / roiH.toFloat()
            val pad = 3f * resources.displayMetrics.density
            RectF(
                (roiViewRect.left + chosen.second.left * sx - pad).coerceAtLeast(roiViewRect.left),
                (roiViewRect.top + chosen.second.top * sy - pad).coerceAtLeast(roiViewRect.top),
                (roiViewRect.left + chosen.second.right * sx + pad).coerceAtMost(roiViewRect.right),
                (roiViewRect.top + chosen.second.bottom * sy + pad).coerceAtMost(roiViewRect.bottom),
            )
        } else {
            null
        }

        val res = buildSingleSelectionOcrResult(
            primaryText = chosen.first,
            extraLines = sortedChars.map { it.first },
            latencyMs = latencyMs,
            extraElements = sortedChars.map { it.first },
            previewBitmap = previewBitmap,
        )
        return res to mappedViewBox
    }

    private suspend fun buildSingleSelectionOcrResult(
        primaryText: String,
        extraLines: List<String>,
        latencyMs: Long,
        extraElements: List<String> = emptyList(),
        previewBitmap: Bitmap? = null,
    ): CameraOcrResult {
        val exactEntry = lookupEntry(primaryText)
        val smart = if (primaryText.length >= 2) {
            appContainer.hskJsonLoader.searchSmartDictionary(primaryText, levelFilter = null, limit = 12)
        } else {
            null
        }

        val resolvedPinyin: String
        val resolvedEnglish: String
        val badgeLabel: String?
        if (exactEntry != null) {
            resolvedPinyin = exactEntry.term.pinyin
            resolvedEnglish = exactEntry.term.english
            badgeLabel = exactEntry.levelLabel
        } else if (smart != null && smart.segments.isNotEmpty()) {
            resolvedPinyin = smart.sentenceSummaryPinyin
            resolvedEnglish = smart.sentenceSummaryEnglish
            badgeLabel = "${smart.segments.size} Words"
        } else {
            val charInfos = primaryText.map { ch ->
                val s = ch.toString()
                s to lookupEntry(s)
            }
            resolvedPinyin = charInfos.joinToString(" ") { (ch, e) -> e?.term?.pinyin ?: ch }
            resolvedEnglish = charInfos.mapNotNull { (ch, e) ->
                e?.let { "$ch: ${it.term.english.split(";", "/").firstOrNull()?.trim()}" }
            }.joinToString("  •  ").ifBlank {
                "Not found in HSK 1-9 lexicon. Tap 'Search' to explore."
            }
            badgeLabel = if (primaryText.length > 1) "${primaryText.length} Chars" else "OCR"
        }

        val altStrings = LinkedHashSet<String>().apply {
            add(primaryText)
            smart?.segments?.forEach { add(it.primaryEntry.term.simplified) }
            if (primaryText.length > 1) {
                primaryText.forEach { add(it.toString()) }
            }
            extraElements.forEach { if (it.length in 1..4) add(it) }
            extraLines.forEach { if (it.length in 1..6) add(it) }
        }

        val alternatives = altStrings
            .take(10)
            .mapIndexed { idx, token ->
                val e = lookupEntry(token)
                HanziCandidate(
                    hanzi = token,
                    pinyin = e?.term?.pinyin ?: if (token == primaryText) resolvedPinyin else "",
                    english = e?.term?.english ?: if (token == primaryText) resolvedEnglish else "Character",
                    score = (0.98f - idx * 0.04f).coerceAtLeast(0.50f),
                )
            }

        return CameraOcrResult(
            hasSignal = true,
            detectedText = primaryText,
            pinyin = resolvedPinyin,
            english = resolvedEnglish,
            hskLevelLabel = badgeLabel,
            confidence = 0.96f,
            inferenceLatencyMs = latencyMs,
            slotCount = primaryText.length,
            alternatives = alternatives,
            matchedEntry = exactEntry,
            previewBitmap = previewBitmap,
        )
    }

    private fun lookupEntry(hanzi: String): DictionaryEntry? {
        if (hanzi.isEmpty()) return null
        return entriesBySimplified[hanzi] ?: entriesByTraditional[hanzi]
    }

    private fun isCjkChar(c: Char): Boolean = c.code in 0x4E00..0x9FFF

    private fun renderOcrResult(result: CameraOcrResult) {
        val b = _binding ?: return

        result.previewBitmap?.let { bmp ->
            b.ivOcrModelPreview.setImageBitmap(bmp)
        }

        if (!result.hasSignal || result.detectedText.isEmpty()) {
            val elapsedSinceLastMatch = System.currentTimeMillis() - lastNonEmptyDetectionMs
            if (!isLensMode && activeDetectedText.isNotEmpty() && elapsedSinceLastMatch < EMPTY_GRACE_WINDOW_MS) {
                return
            }
            activeDetectedText = ""
            activeDetectedPinyin = ""
            b.tvOcrHanzi.text = "—"
            b.tvOcrPinyin.text = when {
                isLensMode -> "Tap any box on the photo to inspect"
                activeMode == ActiveOcrMode.AUTO_BOX -> "Point camera at Chinese text..."
                else -> "Aim box at 1 Hanzi..."
            }
            b.tvOcrEnglish.text = if (activeMode == ActiveOcrMode.AUTO_BOX) {
                "Tap any word box or 📸 Snap for interactive Pinyin overlay."
            } else {
                "Keep character centered inside the gold frame with clear lighting."
            }
            b.tvOcrMeta.text = "Google ML Kit Chinese OCR · waiting for Hanzi"
            b.btnOcrOpenDict.isEnabled = false
            b.btnOcrOpenDict.text = "🔍 Search in Dictionary"
            b.btnOcrSearchLine.visibility = View.GONE
            b.btnOcrSpeak.isEnabled = false
            b.btnOcrSpeak.alpha = 0.45f
            b.llOcrAlternatives.removeAllViews()
            return
        }

        lastNonEmptyDetectionMs = System.currentTimeMillis()
        applyCandidateDisplay(
            hanzi = result.detectedText,
            pinyin = result.pinyin,
            english = result.english,
            hskLevelLabel = result.hskLevelLabel,
            latencyMs = result.inferenceLatencyMs,
        )
        populateAlternativeChips(result.alternatives, result.inferenceLatencyMs)
    }

    private fun refreshToneColoredDisplay() {
        val b = _binding ?: return
        val toneEnabled = appContainer.engineSettingsManager.toneColorsEnabled.value
        val fallbackGold = ContextCompat.getColor(requireContext(), R.color.hq_gold)
        val fallbackJade = ContextCompat.getColor(requireContext(), R.color.hq_jade)

        b.tvOcrHanzi.setTextColor(fallbackGold)
        b.tvOcrHanzi.text = MandarinToneColorizer.colorizeHanzi(
            hanzi = activeDetectedText,
            pinyin = activeDetectedPinyin,
            enabled = toneEnabled,
        )
        b.tvOcrPinyin.setTextColor(fallbackJade)
        b.tvOcrPinyin.text = MandarinToneColorizer.colorizePinyin(
            pinyin = activeDetectedPinyin.ifBlank { "Detected Hanzi" },
            enabled = toneEnabled,
        )
    }

    private fun applyCandidateDisplay(
        hanzi: String,
        pinyin: String,
        english: String,
        hskLevelLabel: String?,
        latencyMs: Long,
    ) {
        val b = _binding ?: return
        activeDetectedText = hanzi
        activeDetectedPinyin = pinyin
        refreshToneColoredDisplay()

        b.tvOcrEnglish.text = english.ifBlank { "Tap 'Search' to inspect examples." }
        val badge = hskLevelLabel?.let { "$it · " }.orEmpty()
        val modeTag = if (isLensMode) "Lens Snapshot" else "ML Kit"
        b.tvOcrMeta.text = "${badge}${latencyMs}ms $modeTag"

        b.btnOcrOpenDict.isEnabled = true
        val previewWord = if (hanzi.length > 6) "${hanzi.take(6)}…" else hanzi
        b.btnOcrOpenDict.text = "🔍 Search \"$previewWord\""
        b.btnOcrSearchLine.visibility = if (
            activeFullLineText.length > hanzi.length && activeFullLineText.isNotBlank()
        ) {
            View.VISIBLE
        } else {
            View.GONE
        }
        b.btnOcrSpeak.isEnabled = true
        b.btnOcrSpeak.alpha = 1.0f
    }

    private fun populateAlternativeChips(
        alternatives: List<HanziCandidate>,
        latencyMs: Long,
    ) {
        val b = _binding ?: return
        b.llOcrAlternatives.removeAllViews()
        val ctx = requireContext()
        val settings = appContainer.engineSettingsManager
        val toneEnabled = settings.toneColorsEnabled.value
        val activeBg = ctx.resolveAttrRes(R.attr.hqStatPillBg, R.drawable.bg_stat_box)
        val idleBg = ctx.resolveAttrRes(R.attr.hqCardBg, R.drawable.bg_card)

        alternatives.forEachIndexed { index, cand ->
            val chip = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(if (index == 0) activeBg else idleBg)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    marginEnd = dp(8)
                }
                isClickable = true
                isFocusable = true
            }

            val tvChar = TextView(ctx).apply {
                setTextColor(
                    ContextCompat.getColor(
                        ctx,
                        if (index == 0) R.color.hq_gold else R.color.hq_text_primary,
                    ),
                )
                text = MandarinToneColorizer.colorizeHanzi(cand.hanzi, cand.pinyin, toneEnabled)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }

            val subText = cand.pinyin.ifBlank { "Inspect" }
            val tvSub = TextView(ctx).apply {
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
                text = MandarinToneColorizer.colorizePinyin(subText, toneEnabled && cand.pinyin.isNotBlank())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                gravity = Gravity.CENTER
            }

            chip.addView(tvChar)
            chip.addView(tvSub)

            chip.attachSpringPress(settings)
            chip.setOnClickListener {
                for (i in 0 until b.llOcrAlternatives.childCount) {
                    val child = b.llOcrAlternatives.getChildAt(i) as? LinearLayout ?: continue
                    val selected = (child === chip)
                    child.setBackgroundResource(if (selected) activeBg else idleBg)
                }
                if (!isFrozen && !isLensMode) {
                    setFrozenState(frozen = true, autoLocked = false)
                }
                val entry = lookupEntry(cand.hanzi)
                applyCandidateDisplay(
                    hanzi = cand.hanzi,
                    pinyin = entry?.term?.pinyin ?: cand.pinyin,
                    english = entry?.term?.english ?: cand.english,
                    hskLevelLabel = entry?.levelLabel,
                    latencyMs = latencyMs,
                )
            }

            b.llOcrAlternatives.addView(chip)
        }
    }

    private fun initTextToSpeech() {
        tts = TextToSpeech(requireContext().applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                isTtsReady = res != TextToSpeech.LANG_MISSING_DATA &&
                    res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    private fun speakMandarin(text: String) {
        val settings = appContainer.engineSettingsManager
        val edgeAvailable = TtsHelper.canAttemptEdgeTts(settings)
        if (!edgeAvailable && !isTtsReady) {
            Toast.makeText(requireContext(), "Mandarin TTS is initializing...", Toast.LENGTH_SHORT).show()
            return
        }
        TtsHelper.speakMandarin(
            tts = if (isTtsReady) tts else null,
            text = text,
            settings = settings,
            utteranceId = "hsk_ocr_${text.hashCode()}",
            onErrorToast = { msg ->
                if (isAdded) {
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics,
        ).roundToInt()
    }

    override fun onDestroyView() {
        cameraProvider?.unbindAll()
        boundCamera = null
        cameraProvider = null
        textRecognizer?.close()
        textRecognizer = null
        analysisExecutor?.shutdownNow()
        analysisExecutor = null
        _binding?.lensPhotoOverlay?.clearSnapshot()
        lensBitmap?.let { if (!it.isRecycled) it.recycle() }
        lensBitmap = null
        TtsHelper.stopAll(tts)
        tts?.shutdown()
        tts = null
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val RESULT_KEY_OCR = "camera_ocr_result"
        const val EXTRA_DETECTED_HANZI = "detected_hanzi"
        private const val ANALYSIS_INTERVAL_MS = 220L
        private const val MIN_AUTO_HOLD_MS = 1400L
        private const val EMPTY_GRACE_WINDOW_MS = 600L
        private const val BOX_RETENTION_MS = 450L
        private const val MAX_AUTO_ANALYSIS_PX = 720
        private const val MAX_LENS_ANALYSIS_PX = 1440
        private val INVERT_COLOR_MATRIX = ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }
}
