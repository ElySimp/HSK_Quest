package com.faldo.hsk_quest.ui.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import com.faldo.hsk_quest.util.MandarinToneColorizer
import kotlin.math.min

/**
 * Interactive Google Lens-style snapshot viewer overlaid over a frozen camera photo.
 * Renders tone-colored Pinyin pills directly underneath each detected Hanzi word,
 * supports pinch-to-zoom, panning, double-tap zoom reset, and tap-to-inspect word selection.
 */
class LensPhotoOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private var photoBitmap: Bitmap? = null
    private var wordBoxes: List<DetectedOcrBox> = emptyList()
    private var selectedWordId: String? = null
    private var showPinyinBelow: Boolean = true
    private var toneColorsEnabled: Boolean = true

    var onWordTapped: ((DetectedOcrBox) -> Unit)? = null

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val unselectedFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#245EEAD4")
        style = Paint.Style.FILL
    }
    private val unselectedStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC5EEAD4")
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }
    private val selectedFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#33D4AF6A")
        style = Paint.Style.FILL
    }
    private val selectedStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD4AF6A")
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
    }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E00A0C12")
        style = Paint.Style.FILL
    }
    private val selectedPillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F0141724")
        style = Paint.Style.FILL
    }
    private val selectedPillBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#AAD4AF6A")
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * density
    }
    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F6F7FB")
        typeface = Typeface.DEFAULT_BOLD
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            11.5f,
            resources.displayMetrics,
        )
    }

    private val baseMatrix = Matrix()
    private val drawMatrix = Matrix()
    private val inverseMatrix = Matrix()
    private val tmpRect = RectF()
    private val pillRect = RectF()
    private val drawnPillRects = ArrayList<RectF>()

    private var userScale = 1f
    private var panX = 0f
    private var panY = 0f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val prevScale = userScale
                val nextScale = (userScale * detector.scaleFactor).coerceIn(1f, 3.5f)
                if (nextScale != prevScale) {
                    val ratio = nextScale / prevScale
                    panX = detector.focusX - (detector.focusX - panX) * ratio
                    panY = detector.focusY - (detector.focusY - panY) * ratio
                    userScale = nextScale
                    clampPan()
                    invalidate()
                }
                return true
            }
        },
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (userScale > 1.01f) {
                    panX -= distanceX
                    panY -= distanceY
                    clampPan()
                    invalidate()
                    return true
                }
                return false
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (userScale > 1.15f) {
                    resetTransform()
                } else {
                    val target = 2.1f
                    panX = e.x - (e.x - panX) * (target / userScale)
                    panY = e.y - (e.y - panY) * (target / userScale)
                    userScale = target
                    clampPan()
                    invalidate()
                }
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                handleTap(e.x, e.y)
                return true
            }
        },
    )

    fun setPhotoAndWords(
        bitmap: Bitmap?,
        words: List<DetectedOcrBox>,
        selectedId: String?,
    ) {
        photoBitmap = bitmap
        wordBoxes = words
        selectedWordId = selectedId
        resetTransform()
        recomputeBaseMatrix()
        invalidate()
    }

    fun setSelectedWordId(id: String?) {
        if (selectedWordId != id) {
            selectedWordId = id
            invalidate()
        }
    }

    fun setShowPinyinBelow(show: Boolean) {
        if (showPinyinBelow != show) {
            showPinyinBelow = show
            invalidate()
        }
    }

    fun setToneColorsEnabled(enabled: Boolean) {
        if (toneColorsEnabled != enabled) {
            toneColorsEnabled = enabled
            invalidate()
        }
    }

    fun clearSnapshot() {
        photoBitmap = null
        wordBoxes = emptyList()
        selectedWordId = null
        resetTransform()
        invalidate()
    }

    private fun resetTransform() {
        userScale = 1f
        panX = 0f
        panY = 0f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recomputeBaseMatrix()
    }

    private fun recomputeBaseMatrix() {
        val bmp = photoBitmap ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f || bmp.width <= 0 || bmp.height <= 0) return

        val scale = min(w / bmp.width.toFloat(), h / bmp.height.toFloat())
        val dx = (w - bmp.width * scale) / 2f
        val dy = (h - bmp.height * scale) / 2f
        baseMatrix.reset()
        baseMatrix.postScale(scale, scale)
        baseMatrix.postTranslate(dx, dy)
    }

    private fun clampPan() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val maxPanX = (w * (userScale - 1f)).coerceAtLeast(0f)
        val maxPanY = (h * (userScale - 1f)).coerceAtLeast(0f)
        panX = panX.coerceIn(-maxPanX, maxPanX * 0.5f + w * 0.25f)
        panY = panY.coerceIn(-maxPanY, maxPanY * 0.5f + h * 0.25f)
        if (userScale <= 1.01f) {
            panX = 0f
            panY = 0f
        }
    }

    private fun updateDrawMatrix() {
        drawMatrix.set(baseMatrix)
        drawMatrix.postScale(userScale, userScale)
        drawMatrix.postTranslate(panX, panY)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val scaleHandled = scaleDetector.onTouchEvent(event)
        val gestureHandled = gestureDetector.onTouchEvent(event)
        return scaleHandled || gestureHandled || super.onTouchEvent(event)
    }

    private fun handleTap(viewX: Float, viewY: Float) {
        if (wordBoxes.isEmpty()) return
        updateDrawMatrix()
        if (!drawMatrix.invert(inverseMatrix)) return

        val pt = floatArrayOf(viewX, viewY)
        inverseMatrix.mapPoints(pt)
        val imgX = pt[0]
        val imgY = pt[1]
        val slopImg = (16f * density) / userScale.coerceAtLeast(1f)

        val hit = wordBoxes
            .filter { box ->
                imgX >= box.rect.left - slopImg &&
                    imgX <= box.rect.right + slopImg &&
                    imgY >= box.rect.top - slopImg &&
                    imgY <= box.rect.bottom + slopImg
            }
            .minByOrNull { box ->
                val dx = imgX - box.rect.centerX()
                val dy = imgY - box.rect.centerY()
                dx * dx + dy * dy
            }
        if (hit != null) {
            selectedWordId = hit.id
            invalidate()
            onWordTapped?.invoke(hit)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = photoBitmap ?: return
        if (bmp.isRecycled) return

        updateDrawMatrix()
        canvas.drawBitmap(bmp, drawMatrix, bitmapPaint)

        if (wordBoxes.isEmpty()) return

        val boxRadius = 6f * density
        val pillRadius = 6f * density
        drawnPillRects.clear()

        // Draw unselected bounding boxes first
        for (box in wordBoxes) {
            if (box.id == selectedWordId) continue
            drawMatrix.mapRect(tmpRect, box.rect)
            canvas.drawRoundRect(tmpRect, boxRadius, boxRadius, unselectedFillPaint)
            canvas.drawRoundRect(tmpRect, boxRadius, boxRadius, unselectedStrokePaint)
        }

        // Draw selected bounding box on top
        val selectedBox = wordBoxes.firstOrNull { it.id == selectedWordId }
        if (selectedBox != null) {
            drawMatrix.mapRect(tmpRect, selectedBox.rect)
            canvas.drawRoundRect(tmpRect, boxRadius, boxRadius, selectedFillPaint)
            canvas.drawRoundRect(tmpRect, boxRadius, boxRadius, selectedStrokePaint)
        }

        if (!showPinyinBelow) return

        // Draw selected Pinyin pill first so it is never hidden by neighboring overlaps
        if (selectedBox != null) {
            drawMatrix.mapRect(tmpRect, selectedBox.rect)
            drawPinyinPillBelow(canvas, selectedBox, tmpRect, pillRadius, isSelected = true)
        }

        for (box in wordBoxes) {
            if (box.id == selectedWordId) continue
            drawMatrix.mapRect(tmpRect, box.rect)
            drawPinyinPillBelow(canvas, box, tmpRect, pillRadius, isSelected = false)
        }
    }

    private fun drawPinyinPillBelow(
        canvas: Canvas,
        box: DetectedOcrBox,
        screenBox: RectF,
        pillRadius: Float,
        isSelected: Boolean,
    ) {
        val label = box.pinyin.ifBlank { box.hanzi }
        if (label.isEmpty()) return

        val padH = 6f * density
        val padV = 3f * density
        val fm = pillTextPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val textW = pillTextPaint.measureText(label)
        val pillW = textW + padH * 2f
        val pillH = textH + padV * 2f
        val gap = 4f * density

        val maxLeft = (width - pillW - 6f * density).coerceAtLeast(6f * density)
        val desiredLeft = (screenBox.centerX() - pillW / 2f).coerceIn(6f * density, maxLeft)
        val belowTop = screenBox.bottom + gap
        val desiredTop = if (belowTop + pillH <= height - 8f * density) {
            belowTop
        } else {
            (screenBox.top - gap - pillH).coerceAtLeast(56f * density)
        }

        pillRect.set(desiredLeft, desiredTop, desiredLeft + pillW, desiredTop + pillH)
        if (!isSelected) {
            val overlaps = drawnPillRects.any { RectF.intersects(it, pillRect) }
            if (overlaps) return
        }

        drawnPillRects.add(RectF(pillRect))
        canvas.drawRoundRect(
            pillRect,
            pillRadius,
            pillRadius,
            if (isSelected) selectedPillBgPaint else pillBgPaint,
        )
        if (isSelected) {
            canvas.drawRoundRect(pillRect, pillRadius, pillRadius, selectedPillBorderPaint)
        }

        val baseline = pillRect.top + padV - fm.ascent
        drawToneColoredText(canvas, label, pillRect.left + padH, baseline, isSelected)
    }

    private fun drawToneColoredText(
        canvas: Canvas,
        text: String,
        startX: Float,
        baseline: Float,
        isSelected: Boolean,
    ) {
        if (!toneColorsEnabled) {
            pillTextPaint.color = if (isSelected) {
                Color.parseColor("#FFD4AF6A")
            } else {
                Color.parseColor("#FFF6F7FB")
            }
            canvas.drawText(text, startX, baseline, pillTextPaint)
            return
        }

        val tokens = MandarinToneColorizer.splitPinyinTokens(text)
        var cursorX = startX
        for (token in tokens) {
            pillTextPaint.color = if (token.isSyllable) {
                val tone = MandarinToneColorizer.detectSyllableTone(token.text)
                MandarinToneColorizer.colorForTone(tone)
            } else {
                Color.parseColor("#FFA9AEC0")
            }
            canvas.drawText(token.text, cursorX, baseline, pillTextPaint)
            cursorX += pillTextPaint.measureText(token.text)
        }
    }
}
