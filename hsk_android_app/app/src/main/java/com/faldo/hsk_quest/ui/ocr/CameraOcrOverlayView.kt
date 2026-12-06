package com.faldo.hsk_quest.ui.ocr

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

data class DetectedOcrBox(
    val id: String,
    val rect: RectF,
    val hanzi: String,
    val pinyin: String,
    val isSelected: Boolean,
)

/**
 * Pleco-style target reticle and real-time object-detection bounding box overlay
 * positioned above CameraX PreviewView.
 */
class CameraOcrOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density

    private val scrimPaint = Paint().apply {
        color = Color.parseColor("#8C080D16")
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#55D4AF6A")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D4AF6A")
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
    }

    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#44D4AF6A")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F2E8D5")
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            12f,
            resources.displayMetrics,
        )
    }

    private val unselectedBoxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#335FBF9F")
        style = Paint.Style.FILL
    }

    private val unselectedBoxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF5FBF9F")
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }

    private val selectedBoxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#26D4AF6A")
        style = Paint.Style.FILL
    }

    private val selectedBoxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD4AF6A")
        style = Paint.Style.STROKE
        strokeWidth = 4f * density
    }

    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CC080D16")
        style = Paint.Style.FILL
    }

    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFD4AF6A")
        typeface = Typeface.DEFAULT_BOLD
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            12f,
            resources.displayMetrics,
        )
    }

    private val autoHintTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F2F3F7")
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            12.5f,
            resources.displayMetrics,
        )
    }

    private val roiRect = RectF()
    private val pillRect = RectF()
    private val cornerRadiusPx = 6f * density
    private val touchSlopPx = 14f * density

    private var autoBoxMode: Boolean = true
    private var detectedBoxes: List<DetectedOcrBox> = emptyList()
    private var multiCharMode: Boolean = false
    private var boxScale: Float = 1.0f

    var onBoxTapped: ((DetectedOcrBox) -> Unit)? = null

    fun setAutoBoxMode(enabled: Boolean) {
        if (autoBoxMode != enabled) {
            autoBoxMode = enabled
            if (!enabled) {
                detectedBoxes = emptyList()
            }
            invalidate()
        }
    }

    fun setDetectedBoxes(boxes: List<DetectedOcrBox>) {
        detectedBoxes = boxes
        invalidate()
    }

    fun setMultiCharMode(enabled: Boolean) {
        if (multiCharMode != enabled) {
            multiCharMode = enabled
            recomputeRoi()
            invalidate()
        }
    }

    fun setBoxScale(scale: Float) {
        val clamped = scale.coerceIn(0.65f, 1.35f)
        if (boxScale != clamped) {
            boxScale = clamped
            recomputeRoi()
            invalidate()
        }
    }

    /**
     * Returns the ROI box normalized to [0f..1f] relative to this overlay's dimensions.
     */
    fun getNormalizedRoi(): RectF {
        if (width <= 0 || height <= 0) {
            return if (multiCharMode) {
                RectF(0.10f, 0.36f, 0.90f, 0.64f)
            } else {
                RectF(0.24f, 0.24f, 0.76f, 0.76f)
            }
        }
        if (roiRect.isEmpty) recomputeRoi()
        return RectF(
            (roiRect.left / width).coerceIn(0f, 1f),
            (roiRect.top / height).coerceIn(0f, 1f),
            (roiRect.right / width).coerceIn(0f, 1f),
            (roiRect.bottom / height).coerceIn(0f, 1f),
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recomputeRoi()
    }

    private fun recomputeRoi() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val minDim = min(w, h)
        val boxW: Float
        val boxH: Float
        if (multiCharMode) {
            boxW = (w * 0.78f * boxScale).coerceIn(w * 0.45f, w * 0.92f)
            boxH = (minDim * 0.30f * boxScale).coerceIn(h * 0.18f, h * 0.48f)
        } else {
            val side = (minDim * 0.54f * boxScale).coerceIn(minDim * 0.30f, minDim * 0.84f)
            boxW = side
            boxH = side
        }

        val minTop = h * 0.17f
        val maxBottom = h * 0.84f
        val maxAvailH = (maxBottom - minTop).coerceAtLeast(minDim * 0.25f)
        val clampedH = boxH.coerceAtMost(maxAvailH)

        val cx = w / 2f
        val desiredCy = h * 0.50f
        val halfH = clampedH / 2f
        val cy = desiredCy.coerceIn(minTop + halfH, maxBottom - halfH)
        roiRect.set(
            cx - boxW / 2f,
            cy - halfH,
            cx + boxW / 2f,
            cy + halfH,
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!autoBoxMode || detectedBoxes.isEmpty()) {
            return super.onTouchEvent(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_UP -> {
                val x = event.x
                val y = event.y
                val hit = detectedBoxes
                    .filter { box ->
                        x >= box.rect.left - touchSlopPx &&
                            x <= box.rect.right + touchSlopPx &&
                            y >= box.rect.top - touchSlopPx &&
                            y <= box.rect.bottom + touchSlopPx
                    }
                    .minByOrNull { box ->
                        val dx = x - box.rect.centerX()
                        val dy = y - box.rect.centerY()
                        dx * dx + dy * dy
                    }
                if (hit != null) {
                    onBoxTapped?.invoke(hit)
                }
                return true
            }
            else -> return super.onTouchEvent(event)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        if (autoBoxMode) {
            drawAutoDetectedBoxes(canvas, w, h)
            return
        }

        if (roiRect.isEmpty) recomputeRoi()

        // Four outer scrim rects keep the ROI clear with zero offscreen buffer overhead
        canvas.drawRect(0f, 0f, w, roiRect.top, scrimPaint)
        canvas.drawRect(0f, roiRect.bottom, w, h, scrimPaint)
        canvas.drawRect(0f, roiRect.top, roiRect.left, roiRect.bottom, scrimPaint)
        canvas.drawRect(roiRect.right, roiRect.top, w, roiRect.bottom, scrimPaint)

        // Subtle inner box border and crosshairs
        canvas.drawRect(roiRect, borderPaint)
        val cx = roiRect.centerX()
        val cy = roiRect.centerY()
        if (!multiCharMode) {
            canvas.drawLine(cx, roiRect.top + 12f, cx, roiRect.bottom - 12f, crosshairPaint)
            canvas.drawLine(roiRect.left + 12f, cy, roiRect.right - 12f, cy, crosshairPaint)
        } else {
            canvas.drawLine(roiRect.left + 12f, cy, roiRect.right - 12f, cy, crosshairPaint)
        }

        // Gold L-shaped corner brackets
        val cornerLen = min(roiRect.width(), roiRect.height()) * 0.22f
        val l = roiRect.left
        val t = roiRect.top
        val r = roiRect.right
        val b = roiRect.bottom

        canvas.drawLine(l, t, l + cornerLen, t, cornerPaint)
        canvas.drawLine(l, t, l, t + cornerLen, cornerPaint)

        canvas.drawLine(r - cornerLen, t, r, t, cornerPaint)
        canvas.drawLine(r, t, r, t + cornerLen, cornerPaint)

        canvas.drawLine(l, b, l + cornerLen, b, cornerPaint)
        canvas.drawLine(l, b - cornerLen, l, b, cornerPaint)

        canvas.drawLine(r - cornerLen, b, r, b, cornerPaint)
        canvas.drawLine(r, b - cornerLen, r, b, cornerPaint)

        // Prompt caption above ROI
        val label = if (multiCharMode) {
            "Align Hanzi word/phrase inside bar"
        } else {
            "Center 1 Hanzi inside the square"
        }
        val textY = (roiRect.top - 16f).coerceAtLeast(36f)
        canvas.drawText(label, w / 2f, textY, hintPaint)
    }

    private fun drawAutoDetectedBoxes(canvas: Canvas, viewW: Float, viewH: Float) {
        if (detectedBoxes.isEmpty()) {
            val hint = "Point camera at Chinese text..."
            val textW = autoHintTextPaint.measureText(hint)
            val padH = 14f * density
            val padV = 8f * density
            val fm = autoHintTextPaint.fontMetrics
            val textH = fm.descent - fm.ascent
            val cx = viewW / 2f
            val cy = viewH * 0.52f
            pillRect.set(
                cx - textW / 2f - padH,
                cy - textH / 2f - padV,
                cx + textW / 2f + padH,
                cy + textH / 2f + padV,
            )
            canvas.drawRoundRect(pillRect, cornerRadiusPx * 2f, cornerRadiusPx * 2f, pillBgPaint)
            val baseline = cy - (fm.ascent + fm.descent) / 2f
            canvas.drawText(hint, cx, baseline, autoHintTextPaint)
            return
        }

        // Draw unselected boxes first, then selected box on top
        for (box in detectedBoxes) {
            if (!box.isSelected) {
                canvas.drawRoundRect(box.rect, cornerRadiusPx, cornerRadiusPx, unselectedBoxFillPaint)
                canvas.drawRoundRect(box.rect, cornerRadiusPx, cornerRadiusPx, unselectedBoxStrokePaint)
            }
        }

        val selected = detectedBoxes.firstOrNull { it.isSelected } ?: return
        canvas.drawRoundRect(selected.rect, cornerRadiusPx, cornerRadiusPx, selectedBoxFillPaint)
        canvas.drawRoundRect(selected.rect, cornerRadiusPx, cornerRadiusPx, selectedBoxStrokePaint)

        val tagText = buildTagLabel(selected)
        if (tagText.isEmpty()) return

        val padH = 8f * density
        val padV = 4f * density
        val fm = pillTextPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val textW = pillTextPaint.measureText(tagText)
        val pillW = textW + padH * 2f
        val pillH = textH + padV * 2f
        val gap = 6f * density

        val minTopLimit = 58f * density // Leave room below top floating HUD bar
        val maxLeft = (viewW - pillW - 8f * density).coerceAtLeast(8f * density)
        val pillLeft = selected.rect.left.coerceIn(8f * density, maxLeft)
        val fitsAbove = (selected.rect.top - gap - pillH) >= minTopLimit
        val pillTop = if (fitsAbove) {
            selected.rect.top - gap - pillH
        } else {
            (selected.rect.bottom + gap).coerceAtMost((viewH - pillH - 8f * density).coerceAtLeast(8f * density))
        }

        pillRect.set(pillLeft, pillTop, pillLeft + pillW, pillTop + pillH)
        canvas.drawRoundRect(pillRect, cornerRadiusPx, cornerRadiusPx, pillBgPaint)
        val baseline = pillTop + padV - fm.ascent
        canvas.drawText(tagText, pillLeft + padH, baseline, pillTextPaint)
    }

    private fun buildTagLabel(box: DetectedOcrBox): String {
        val raw = if (box.pinyin.isNotBlank()) "${box.hanzi} · ${box.pinyin}" else box.hanzi
        return if (raw.length > 26) "${raw.take(25)}…" else raw
    }
}
