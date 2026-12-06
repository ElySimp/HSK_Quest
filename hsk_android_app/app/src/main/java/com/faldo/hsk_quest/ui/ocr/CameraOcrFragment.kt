package com.faldo.hsk_quest.ui.ocr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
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
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.local.DictionaryEntry
import com.faldo.hsk_quest.databinding.FragmentCameraOcrBinding
import com.faldo.hsk_quest.engine.CameraOcrResult
import com.faldo.hsk_quest.engine.OcrPolarityMode
import com.faldo.hsk_quest.engine.OcrScanMode
import com.faldo.hsk_quest.ui.practice.HanziCandidate
import com.faldo.hsk_quest.util.HapticHelper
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
 * Pleco-style real-time Camera OCR scanner powered by Google ML Kit Chinese Text Recognition.
 * Crops live CameraX frames strictly inside the reticle ROI, recognizes single Hanzi or full
 * Chinese phrases, and resolves Pinyin and English meanings against the HSK 1-9 dictionary.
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
        MULTI,
    }

    @Volatile
    private var activeMode: ActiveOcrMode = ActiveOcrMode.AUTO_BOX

    @Volatile
    private var scanMode: OcrScanMode = OcrScanMode.SINGLE

    @Volatile
    private var polarityMode: OcrPolarityMode = OcrPolarityMode.DARK_INK_ON_LIGHT

    @Volatile
    private var isFrozen: Boolean = false

    private var isTorchOn: Boolean = false
    private var boxSizeStep: Int = 1 // 0 = S, 1 = M, 2 = L
    private var activeDetectedText: String = ""
    private var lastNonEmptyDetectionMs: Long = 0L

    private var lastAutoSelectedHanzi: String = ""
    private var pendingSwitchHanzi: String = ""
    private var pendingSwitchStreak: Int = 0
    private var lastAutoBoxes: List<DetectedOcrBox> = emptyList()
    private var lastAutoBoxesMs: Long = 0L

    private val isAnalyzing = AtomicBoolean(false)
    private var lastAnalysisMs: Long = 0L

    private val requestCameraPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                binding.layoutOcrPermissionDenied.visibility = View.GONE
                startCamera()
            } else {
                binding.layoutOcrPermissionDenied.visibility = View.VISIBLE
                val permanentlyDenied = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                binding.btnGrantCameraPermission.text = if (permanentlyDenied) {
                    "⚙️ Open App Settings"
                } else {
                    "Enable Camera"
                }
                showHqToast("Camera permission is required for live Hanzi OCR.")
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentCameraOcrBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        analysisExecutor = Executors.newSingleThreadExecutor()
        textRecognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        initTextToSpeech()
        setupControls()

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

    private fun setupControls() {
        binding.btnOcrBack.setOnClickListener {
            findNavController().navigateUp()
        }

        binding.btnGrantCameraPermission.setOnClickListener {
            val permanentlyDenied = !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) &&
                ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
            if (permanentlyDenied && binding.btnGrantCameraPermission.text.toString().contains("Settings")) {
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

        binding.btnModeMulti.setOnClickListener {
            applyActiveMode(ActiveOcrMode.MULTI)
        }

        binding.ocrOverlayView.onBoxTapped = { tapped ->
            handleTappedDetectedBox(tapped)
        }

        binding.btnOcrPolarity.setOnClickListener {
            polarityMode = if (polarityMode == OcrPolarityMode.DARK_INK_ON_LIGHT) {
                OcrPolarityMode.LIGHT_INK_ON_DARK
            } else {
                OcrPolarityMode.DARK_INK_ON_LIGHT
            }
            binding.btnOcrPolarity.text = if (polarityMode == OcrPolarityMode.DARK_INK_ON_LIGHT) {
                "🌓 Dark Ink"
            } else {
                "🌓 Light Ink"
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
            binding.btnOcrTorch.text = if (isTorchOn) "🔦 ON" else "🔦 OFF"
            binding.btnOcrTorch.setBackgroundResource(
                if (isTorchOn) R.drawable.bg_card_gold_border else R.drawable.bg_stat_box,
            )
            binding.btnOcrTorch.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (isTorchOn) R.color.hq_gold else R.color.hq_text_secondary,
                ),
            )
        }

        binding.btnRoiSize.setOnClickListener {
            boxSizeStep = (boxSizeStep + 1) % 3
            val (label, scale) = when (boxSizeStep) {
                0 -> "📐 Box: S" to 0.72f
                1 -> "📐 Box: M" to 1.00f
                else -> "📐 Box: L" to 1.28f
            }
            binding.btnRoiSize.text = label
            binding.ocrOverlayView.setBoxScale(scale)
        }

        binding.btnOcrFreeze.setOnClickListener {
            isFrozen = !isFrozen
            binding.btnOcrFreeze.text = if (isFrozen) "▶️ Live" else "⏸ Freeze"
            binding.btnOcrFreeze.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (isFrozen) R.color.hq_gold else R.color.hq_jade,
                ),
            )
        }

        binding.btnOcrSpeak.setOnClickListener {
            if (activeDetectedText.isNotEmpty()) {
                speakMandarin(activeDetectedText)
            }
        }

        binding.btnOcrOpenDict.setOnClickListener {
            val query = activeDetectedText.trim()
            if (query.isEmpty()) return@setOnClickListener
            parentFragmentManager.setFragmentResult(
                RESULT_KEY_OCR,
                Bundle().apply { putString(EXTRA_DETECTED_HANZI, query) },
            )
            findNavController().navigateUp()
        }

        applyActiveMode(ActiveOcrMode.AUTO_BOX)
        binding.btnOcrSpeak.isEnabled = false
        binding.btnOcrSpeak.alpha = 0.45f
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
        val isMulti = mode == ActiveOcrMode.MULTI

        if (!isAuto) {
            scanMode = if (isMulti) OcrScanMode.MULTI else OcrScanMode.SINGLE
            binding.ocrOverlayView.setMultiCharMode(isMulti)
        }
        binding.ocrOverlayView.setAutoBoxMode(isAuto)
        binding.btnRoiSize.visibility = if (isAuto) View.GONE else View.VISIBLE
        binding.cardOcrAiPreview.visibility = if (isAuto) View.GONE else View.VISIBLE

        if (isAuto) {
            lastAutoSelectedHanzi = ""
            pendingSwitchHanzi = ""
            pendingSwitchStreak = 0
        } else {
            lastAutoBoxes = emptyList()
        }

        val ctx = requireContext()
        val activeColor = ContextCompat.getColor(ctx, R.color.hq_gold)
        val mutedColor = ContextCompat.getColor(ctx, R.color.hq_text_secondary)

        binding.btnModeAuto.setBackgroundResource(if (isAuto) R.drawable.bg_stat_box else R.drawable.bg_card)
        binding.btnModeAuto.setTextColor(if (isAuto) activeColor else mutedColor)

        binding.btnModeSingle.setBackgroundResource(if (isSingle) R.drawable.bg_stat_box else R.drawable.bg_card)
        binding.btnModeSingle.setTextColor(if (isSingle) activeColor else mutedColor)

        binding.btnModeMulti.setBackgroundResource(if (isMulti) R.drawable.bg_stat_box else R.drawable.bg_card)
        binding.btnModeMulti.setTextColor(if (isMulti) activeColor else mutedColor)
    }

    private fun handleTappedDetectedBox(tapped: DetectedOcrBox) {
        val b = _binding ?: return
        HapticHelper.light(b.ocrOverlayView, appContainer.engineSettingsManager)

        lastAutoSelectedHanzi = tapped.hanzi
        pendingSwitchHanzi = ""
        pendingSwitchStreak = 0
        val updatedBoxes = lastAutoBoxes.map { it.copy(isSelected = it.id == tapped.id) }
        lastAutoBoxes = updatedBoxes
        b.ocrOverlayView.setDetectedBoxes(updatedBoxes)

        if (!isFrozen) {
            isFrozen = true
            b.btnOcrFreeze.text = "▶️ Live"
            b.btnOcrFreeze.setTextColor(ContextCompat.getColor(requireContext(), R.color.hq_gold))
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val resolved = withContext(Dispatchers.Default) {
                buildSingleSelectionOcrResult(
                    primaryText = tapped.hanzi,
                    extraLines = updatedBoxes.map { it.hanzi },
                    latencyMs = 1L,
                )
            }
            if (_binding != null) {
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
                val now = System.currentTimeMillis()
                if (
                    recognizer == null ||
                    currentBinding == null ||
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
                val scanSnapshot = scanMode
                val polaritySnapshot = polarityMode

                val frameBitmap: Bitmap? = try {
                    if (modeAtCapture == ActiveOcrMode.AUTO_BOX) {
                        extractVisibleFrameBitmap(imageProxy, pvW, pvH, polaritySnapshot, MAX_AUTO_ANALYSIS_PX)
                    } else {
                        val roi = currentBinding.ocrOverlayView.getNormalizedRoi()
                        cropRoiBitmap(imageProxy, pvW, pvH, roi, polaritySnapshot)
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
                                    if (!isFrozen && _binding != null && activeMode == ActiveOcrMode.AUTO_BOX) {
                                        applyAutoBoxOutcome(autoOutcome)
                                    }
                                } finally {
                                    isAnalyzing.set(false)
                                }
                            }
                        } else {
                            viewLifecycleOwner.lifecycleScope.launch {
                                try {
                                    val result = withContext(Dispatchers.Default) {
                                        buildMlKitOcrResult(
                                            visionText = visionText,
                                            roiW = frameW,
                                            roiH = frameH,
                                            scanMode = scanSnapshot,
                                            latencyMs = latencyMs,
                                            previewBitmap = frameBitmap,
                                        )
                                    }
                                    if (!isFrozen && _binding != null && activeMode != ActiveOcrMode.AUTO_BOX) {
                                        renderOcrResult(result)
                                    }
                                } finally {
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

    private data class AutoBoxCandidate(
        val id: String,
        val rect: RectF,
        val hanzi: String,
        val pinyin: String,
        val distToCenter: Double,
        val fullResult: CameraOcrResult?,
    )

    private data class AutoBoxOutcome(
        val candidates: List<AutoBoxCandidate>,
        val latencyMs: Long,
    )

    /**
     * Converts CameraX ImageProxy to an upright Bitmap matching the PreviewView FILL_CENTER
     * visible area and downscales its longest edge to [maxSidePx] for full-frame detection.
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

    private suspend fun buildAutoBoxOcrResult(
        visionText: Text,
        frameW: Int,
        frameH: Int,
        pvW: Int,
        pvH: Int,
        latencyMs: Long,
    ): AutoBoxOutcome {
        if (frameW <= 0 || frameH <= 0 || pvW <= 0 || pvH <= 0) {
            return AutoBoxOutcome(emptyList(), latencyMs)
        }
        val sx = pvW.toFloat() / frameW.toFloat()
        val sy = pvH.toFloat() / frameH.toFloat()
        val padPx = 4f * resources.displayMetrics.density
        val centerX = pvW / 2.0
        val centerY = pvH / 2.0

        val rawLines = visionText.textBlocks
            .flatMap { it.lines }
            .mapNotNull { line ->
                val clean = line.text.filter { isCjkChar(it) }.take(14)
                val box = line.boundingBox ?: return@mapNotNull null
                if (clean.isEmpty()) return@mapNotNull null
                val mapped = RectF(
                    (box.left * sx - padPx).coerceIn(0f, pvW.toFloat()),
                    (box.top * sy - padPx).coerceIn(0f, pvH.toFloat()),
                    (box.right * sx + padPx).coerceIn(0f, pvW.toFloat()),
                    (box.bottom * sy + padPx).coerceIn(0f, pvH.toFloat()),
                )
                if (mapped.width() < 8f || mapped.height() < 8f) return@mapNotNull null
                val dist = hypot(mapped.centerX() - centerX, mapped.centerY() - centerY)
                Triple(clean, mapped, dist)
            }
            .sortedBy { it.third }
            .take(16)

        if (rawLines.isEmpty()) {
            return AutoBoxOutcome(emptyList(), latencyMs)
        }

        val allLineTexts = rawLines.map { it.first }
        val activeSnap = lastAutoSelectedHanzi
        val candidates = rawLines.mapIndexed { idx, (hanzi, rect, dist) ->
            val quickPinyin = quickPinyinFor(hanzi)
            val shouldResolveFull = idx == 0 || (activeSnap.isNotEmpty() && hanzi == activeSnap)
            val fullRes = if (shouldResolveFull) {
                buildSingleSelectionOcrResult(
                    primaryText = hanzi,
                    extraLines = allLineTexts,
                    latencyMs = latencyMs,
                )
            } else {
                null
            }
            AutoBoxCandidate(
                id = "${idx}_$hanzi",
                rect = rect,
                hanzi = hanzi,
                pinyin = fullRes?.pinyin ?: quickPinyin,
                distToCenter = dist,
                fullResult = fullRes,
            )
        }
        return AutoBoxOutcome(candidates, latencyMs)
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
            lastAutoSelectedHanzi = ""
            pendingSwitchHanzi = ""
            pendingSwitchStreak = 0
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
                )
            )
            return
        }

        val nearest = cands.first()
        val prevMatch = cands.firstOrNull { it.hanzi == lastAutoSelectedHanzi }
        val chosen = if (prevMatch == null || prevMatch.hanzi == nearest.hanzi) {
            pendingSwitchHanzi = ""
            pendingSwitchStreak = 0
            nearest
        } else if (nearest.distToCenter < prevMatch.distToCenter * 0.85) {
            if (pendingSwitchHanzi == nearest.hanzi) {
                pendingSwitchStreak++
            } else {
                pendingSwitchHanzi = nearest.hanzi
                pendingSwitchStreak = 1
            }
            if (pendingSwitchStreak >= 2) {
                pendingSwitchHanzi = ""
                pendingSwitchStreak = 0
                nearest
            } else {
                prevMatch
            }
        } else {
            pendingSwitchHanzi = ""
            pendingSwitchStreak = 0
            prevMatch
        }

        lastAutoSelectedHanzi = chosen.hanzi
        lastAutoBoxesMs = now
        val overlayBoxes = cands.map { cand ->
            DetectedOcrBox(
                id = cand.id,
                rect = cand.rect,
                hanzi = cand.hanzi,
                pinyin = cand.pinyin,
                isSelected = cand.id == chosen.id,
            )
        }
        lastAutoBoxes = overlayBoxes
        b.ocrOverlayView.setDetectedBoxes(overlayBoxes)

        val resolvedResult = chosen.fullResult ?: withContext(Dispatchers.Default) {
            buildSingleSelectionOcrResult(
                primaryText = chosen.hanzi,
                extraLines = cands.map { it.hanzi },
                latencyMs = outcome.latencyMs,
            )
        }
        if (!isFrozen && _binding != null && activeMode == ActiveOcrMode.AUTO_BOX) {
            renderOcrResult(resolvedResult)
        }
    }

    private fun quickPinyinFor(hanzi: String): String {
        lookupEntry(hanzi)?.let { return it.term.pinyin }
        return hanzi.mapNotNull { ch -> lookupEntry(ch.toString())?.term?.pinyin }
            .joinToString(" ")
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
                "Not found in HSK 1-9 lexicon. Tap 'Open in Dictionary' to search."
            }
            badgeLabel = if (primaryText.length > 1) "${primaryText.length} Chars" else "OCR"
        }

        val altStrings = LinkedHashSet<String>().apply {
            add(primaryText)
            smart?.segments?.forEach { add(it.primaryEntry.term.simplified) }
            extraElements.forEach { if (it.length in 1..4) add(it) }
            extraLines.forEach { if (it.length in 1..6) add(it) }
            primaryText.forEach { add(it.toString()) }
        }

        val alternatives = altStrings
            .take(8)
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

    private suspend fun buildMlKitOcrResult(
        visionText: Text,
        roiW: Int,
        roiH: Int,
        scanMode: OcrScanMode,
        latencyMs: Long,
        previewBitmap: Bitmap,
    ): CameraOcrResult {
        val cx = roiW / 2f
        val cy = roiH / 2f

        val cjkLines = visionText.textBlocks
            .flatMap { it.lines }
            .mapNotNull { line ->
                val clean = line.text.filter { isCjkChar(it) }
                if (clean.isEmpty()) return@mapNotNull null
                val box = line.boundingBox
                val dist = if (box != null) {
                    hypot((box.centerX() - cx).toDouble(), (box.centerY() - cy).toDouble())
                } else {
                    Double.MAX_VALUE
                }
                Pair(clean, dist)
            }
            .sortedBy { it.second }

        if (cjkLines.isEmpty()) {
            return CameraOcrResult(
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
        }

        val cjkElements = visionText.textBlocks
            .flatMap { it.lines }
            .flatMap { it.elements }
            .mapNotNull { elem ->
                val clean = elem.text.filter { isCjkChar(it) }
                if (clean.isEmpty()) return@mapNotNull null
                val box = elem.boundingBox
                val dist = if (box != null) {
                    hypot((box.centerX() - cx).toDouble(), (box.centerY() - cy).toDouble())
                } else {
                    Double.MAX_VALUE
                }
                Triple(clean, box, dist)
            }
            .sortedBy { it.third }

        val primaryText: String = if (scanMode == OcrScanMode.SINGLE) {
            val closestElem = cjkElements.firstOrNull()
            val str = closestElem?.first ?: cjkLines.first().first
            if (str.length == 1) {
                str
            } else {
                // Pick the single character within the closest token aligned to the crosshair center
                val box = closestElem?.second
                if (box != null && box.width() > 0) {
                    val relX = ((cx - box.left) / box.width().toFloat()).coerceIn(0f, 0.999f)
                    val charIdx = (relX * str.length).toInt().coerceIn(0, str.length - 1)
                    str[charIdx].toString()
                } else {
                    str.first().toString()
                }
            }
        } else {
            cjkLines.first().first.take(12)
        }

        return buildSingleSelectionOcrResult(
            primaryText = primaryText,
            extraLines = cjkLines.map { it.first },
            latencyMs = latencyMs,
            extraElements = cjkElements.map { it.first },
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
            if (activeDetectedText.isNotEmpty() && elapsedSinceLastMatch < EMPTY_GRACE_WINDOW_MS) {
                return
            }
            activeDetectedText = ""
            b.tvOcrHanzi.text = "—"
            b.tvOcrPinyin.text = when (activeMode) {
                ActiveOcrMode.AUTO_BOX -> "Point camera at Chinese text..."
                ActiveOcrMode.MULTI -> "Aim bar at Hanzi word or sign..."
                ActiveOcrMode.SINGLE -> "Aim box at 1 Hanzi..."
            }
            b.tvOcrEnglish.text = if (activeMode == ActiveOcrMode.AUTO_BOX) {
                "Tap any detected green/gold box on screen to lock & inspect it."
            } else {
                "Keep character centered inside the gold frame with clear lighting."
            }
            b.tvOcrMeta.text = "Google ML Kit Chinese OCR · waiting for Hanzi"
            b.btnOcrOpenDict.isEnabled = false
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
            confidence = result.confidence,
            latencyMs = result.inferenceLatencyMs,
        )
        populateAlternativeChips(result.alternatives, result.inferenceLatencyMs)
    }

    private fun applyCandidateDisplay(
        hanzi: String,
        pinyin: String,
        english: String,
        hskLevelLabel: String?,
        confidence: Float,
        latencyMs: Long,
    ) {
        val b = _binding ?: return
        activeDetectedText = hanzi
        b.tvOcrHanzi.text = hanzi
        b.tvOcrPinyin.text = pinyin.ifBlank { "Detected Hanzi" }
        b.tvOcrEnglish.text = english.ifBlank { "Tap 'Open in Dictionary' to inspect examples." }

        val badge = hskLevelLabel?.let { "$it · " }.orEmpty()
        b.tvOcrMeta.text = "${badge}${latencyMs}ms ML Kit"
        b.btnOcrOpenDict.isEnabled = true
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

        alternatives.forEachIndexed { index, cand ->
            val chip = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundResource(if (index == 0) R.drawable.bg_stat_box else R.drawable.bg_card)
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
                text = cand.hanzi
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                setTextColor(
                    ContextCompat.getColor(
                        ctx,
                        if (index == 0) R.color.hq_gold else R.color.hq_text_primary,
                    ),
                )
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }

            val subText = cand.pinyin.ifBlank { "Inspect" }
            val tvSub = TextView(ctx).apply {
                text = subText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(ContextCompat.getColor(ctx, R.color.hq_jade))
                gravity = Gravity.CENTER
            }

            chip.addView(tvChar)
            chip.addView(tvSub)

            chip.setOnClickListener {
                // Highlight selected chip & freeze automatically so user can read comfortably
                for (i in 0 until b.llOcrAlternatives.childCount) {
                    val child = b.llOcrAlternatives.getChildAt(i) as? LinearLayout ?: continue
                    val selected = (child === chip)
                    child.setBackgroundResource(if (selected) R.drawable.bg_stat_box else R.drawable.bg_card)
                    val charView = child.getChildAt(0) as? TextView
                    charView?.setTextColor(
                        ContextCompat.getColor(
                            ctx,
                            if (selected) R.color.hq_gold else R.color.hq_text_primary,
                        ),
                    )
                }
                if (!isFrozen) {
                    isFrozen = true
                    b.btnOcrFreeze.text = "▶️ Live"
                    b.btnOcrFreeze.setTextColor(ContextCompat.getColor(ctx, R.color.hq_gold))
                }
                val entry = lookupEntry(cand.hanzi)
                applyCandidateDisplay(
                    hanzi = cand.hanzi,
                    pinyin = entry?.term?.pinyin ?: cand.pinyin,
                    english = entry?.term?.english ?: cand.english,
                    hskLevelLabel = entry?.levelLabel,
                    confidence = cand.score,
                    latencyMs = latencyMs,
                )
            }

            b.llOcrAlternatives.addView(chip)
        }
    }

    private fun initTextToSpeech() {
        tts = TextToSpeech(requireContext()) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val res = tts?.setLanguage(Locale.SIMPLIFIED_CHINESE)
                isTtsReady = res != TextToSpeech.LANG_MISSING_DATA &&
                    res != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
    }

    private fun speakMandarin(text: String) {
        if (!isTtsReady) {
            Toast.makeText(requireContext(), "Mandarin TTS is initializing...", Toast.LENGTH_SHORT).show()
            return
        }
        TtsHelper.speakMandarin(
            tts = tts,
            text = text,
            settings = appContainer.engineSettingsManager,
            utteranceId = "hsk_ocr_${text.hashCode()}",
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
        tts?.stop()
        tts?.shutdown()
        tts = null
        _binding = null
        super.onDestroyView()
    }

    companion object {
        const val RESULT_KEY_OCR = "camera_ocr_result"
        const val EXTRA_DETECTED_HANZI = "detected_hanzi"
        private const val ANALYSIS_INTERVAL_MS = 220L
        private const val EMPTY_GRACE_WINDOW_MS = 600L
        private const val BOX_RETENTION_MS = 400L
        private const val MAX_AUTO_ANALYSIS_PX = 720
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
