package com.faldo.hsk_quest.ui.theme

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.max

/**
 * Hardware-accelerated obsidian ambient backdrop rendering two soft diffused color orbs
 * derived from [AmbientPalette]. Smoothly crossfades over 450ms when mood shifts.
 */
class AmbientBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private var currentPrimary: Int = 0xFFD4AF6A.toInt()
    private var currentSecondary: Int = 0xFF5EEAD4.toInt()
    private var currentTopAlpha: Int = 46
    private var currentBottomAlpha: Int = 32

    private var crossfadeAnimator: ValueAnimator? = null
    private val obsidianBgPaint = Paint().apply {
        color = Color.parseColor("#08090D")
        style = Paint.Style.FILL
    }
    private val topBlobPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomBlobPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var cachedWidth = 0
    private var cachedHeight = 0

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setRenderEffect(
                RenderEffect.createBlurEffect(56f, 56f, Shader.TileMode.CLAMP),
            )
        }
    }

    fun setAmbientPalette(palette: AmbientPalette, reducedMotion: Boolean) {
        crossfadeAnimator?.cancel()
        if (reducedMotion || width <= 0 || height <= 0) {
            currentPrimary = palette.accentColor
            currentSecondary = palette.secondaryGlowColor
            currentTopAlpha = palette.topGlowAlpha
            currentBottomAlpha = palette.bottomGlowAlpha
            rebuildShaders()
            invalidate()
            return
        }

        val startPrimary = currentPrimary
        val startSecondary = currentSecondary
        val startTopA = currentTopAlpha
        val startBottomA = currentBottomAlpha

        crossfadeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450L
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val t = anim.animatedFraction
                currentPrimary = ColorUtils.blendARGB(startPrimary, palette.accentColor, t)
                currentSecondary = ColorUtils.blendARGB(startSecondary, palette.secondaryGlowColor, t)
                currentTopAlpha = (startTopA + (palette.topGlowAlpha - startTopA) * t).toInt()
                currentBottomAlpha = (startBottomA + (palette.bottomGlowAlpha - startBottomA) * t).toInt()
                rebuildShaders()
                invalidate()
            }
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cachedWidth = w
        cachedHeight = h
        rebuildShaders()
    }

    private fun rebuildShaders() {
        val w = cachedWidth.toFloat()
        val h = cachedHeight.toFloat()
        if (w <= 0f || h <= 0f) return

        val topR = max(w, h) * 0.62f
        val topStart = ColorUtils.setAlphaComponent(currentPrimary, currentTopAlpha.coerceIn(0, 90))
        topBlobPaint.shader = RadialGradient(
            w * 0.30f,
            h * 0.14f,
            topR,
            intArrayOf(topStart, Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )

        val botR = max(w, h) * 0.56f
        val botStart = ColorUtils.setAlphaComponent(currentSecondary, currentBottomAlpha.coerceIn(0, 80))
        bottomBlobPaint.shader = RadialGradient(
            w * 0.78f,
            h * 0.80f,
            botR,
            intArrayOf(botStart, Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        canvas.drawRect(0f, 0f, w, h, obsidianBgPaint)
        canvas.drawRect(0f, 0f, w, h, topBlobPaint)
        canvas.drawRect(0f, 0f, w, h, bottomBlobPaint)
    }

    override fun onDetachedFromWindow() {
        crossfadeAnimator?.cancel()
        crossfadeAnimator = null
        super.onDetachedFromWindow()
    }
}
