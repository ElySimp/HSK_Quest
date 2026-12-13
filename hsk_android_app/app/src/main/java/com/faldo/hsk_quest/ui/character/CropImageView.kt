package com.faldo.hsk_quest.ui.character

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.max
import kotlin.math.min

/**
 * Interactive pinch-zoom and drag square/circular avatar cropper.
 * Operates completely in-memory without extra third-party library dependencies.
 */
class CropImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var sourceBitmap: Bitmap? = null
    private val imageMatrix = Matrix()
    private val matrixValues = FloatArray(9)

    private var minScale = 1f
    private var maxScale = 6f
    private var activeScale = 1f
    private var translateX = 0f
    private var translateY = 0f

    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false

    private val cropRect = RectF()
    private val clipPath = Path()
    private val scrimPath = Path()

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xAA07090F.toInt()
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF4EFE6.toInt()
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 2f
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val bmp = sourceBitmap ?: return false
                val targetScale = (activeScale * detector.scaleFactor).coerceIn(minScale, maxScale)
                val delta = targetScale / activeScale
                activeScale = targetScale
                translateX = detector.focusX - (detector.focusX - translateX) * delta
                translateY = detector.focusY - (detector.focusY - translateY) * delta
                clampTranslation(bmp)
                invalidate()
                return true
            }
        },
    )

    fun setImageBitmap(bitmap: Bitmap) {
        sourceBitmap = bitmap
        if (width > 0 && height > 0) {
            resetTransform(bitmap)
        }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val side = min(w, h) * 0.82f
        val left = (w - side) / 2f
        val top = (h - side) / 2f
        cropRect.set(left, top, left + side, top + side)

        clipPath.reset()
        clipPath.addOval(cropRect, Path.Direction.CW)

        scrimPath.reset()
        scrimPath.addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
        scrimPath.op(clipPath, Path.Op.DIFFERENCE)

        sourceBitmap?.let { resetTransform(it) }
    }

    private fun resetTransform(bitmap: Bitmap) {
        val cropSide = cropRect.width().coerceAtLeast(1f)
        val bmpW = bitmap.width.toFloat().coerceAtLeast(1f)
        val bmpH = bitmap.height.toFloat().coerceAtLeast(1f)
        minScale = max(cropSide / bmpW, cropSide / bmpH)
        maxScale = minScale * 6f
        activeScale = minScale
        translateX = cropRect.centerX() - (bmpW * activeScale) / 2f
        translateY = cropRect.centerY() - (bmpH * activeScale) / 2f
        clampTranslation(bitmap)
    }

    private fun clampTranslation(bitmap: Bitmap) {
        val scaledW = bitmap.width * activeScale
        val scaledH = bitmap.height * activeScale
        translateX = translateX.coerceIn(cropRect.right - scaledW, cropRect.left)
        translateY = translateY.coerceIn(cropRect.bottom - scaledH, cropRect.top)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val bmp = sourceBitmap ?: return false
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                isDragging = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress && isDragging) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    translateX += dx
                    translateY += dy
                    clampTranslation(bmp)
                    lastTouchX = event.x
                    lastTouchY = event.y
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val newIdx = if (idx == 0) 1 else 0
                if (newIdx < event.pointerCount) {
                    lastTouchX = event.getX(newIdx)
                    lastTouchY = event.getY(newIdx)
                }
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val bmp = sourceBitmap
        if (bmp != null) {
            imageMatrix.reset()
            imageMatrix.postScale(activeScale, activeScale)
            imageMatrix.postTranslate(translateX, translateY)
            canvas.drawBitmap(bmp, imageMatrix, bitmapPaint)
        }
        canvas.drawPath(scrimPath, scrimPaint)
        canvas.drawOval(cropRect, borderPaint)
    }

    /**
     * Renders the visible circular/square crop region into a clean square [Bitmap].
     */
    fun cropSquareBitmap(outputSize: Int = 256): Bitmap? {
        val bmp = sourceBitmap ?: return null
        val cropSide = cropRect.width().coerceAtLeast(1f)
        val ratio = outputSize.toFloat() / cropSide
        val out = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.BLACK)
        val m = Matrix()
        m.postScale(activeScale, activeScale)
        m.postTranslate(translateX - cropRect.left, translateY - cropRect.top)
        m.postScale(ratio, ratio)
        m.getValues(matrixValues)
        c.drawBitmap(bmp, m, bitmapPaint)
        return out
    }
}
