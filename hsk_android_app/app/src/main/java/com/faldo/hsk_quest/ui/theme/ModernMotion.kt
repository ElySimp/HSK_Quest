package com.faldo.hsk_quest.ui.theme

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import com.faldo.hsk_quest.R
import com.faldo.hsk_quest.data.local.EngineSettingsManager
import com.faldo.hsk_quest.ui.theme.ThemeTokens.isModernTheme

/**
 * Tactile spring physics and fluid entrance motion helpers for Modern theme screens.
 * Automatically becomes a no-op when Legacy theme or Reduced Motion is active.
 */
object ModernMotion {

    private val springBackInterpolator = OvershootInterpolator(1.35f)
    private val entranceInterpolator = DecelerateInterpolator(1.6f)

    /**
     * Attaches a gentle physical scale-down/spring-back response on touch without intercepting
     * normal click handling.
     */
    @SuppressLint("ClickableViewAccessibility")
    fun View.attachSpringPress(settings: EngineSettingsManager?) {
        if (!context.isModernTheme()) return
        if (getTag(R.id.tag_modern_spring_attached) == true) return
        setTag(R.id.tag_modern_spring_attached, true)

        setOnTouchListener { v, event ->
            if (settings?.reducedMotionEnabled?.value == true) {
                return@setOnTouchListener false
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(0.968f)
                        .scaleY(0.968f)
                        .setDuration(90L)
                        .setInterpolator(entranceInterpolator)
                        .start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(240L)
                        .setInterpolator(springBackInterpolator)
                        .start()
                }
            }
            false
        }
    }

    /**
     * Staggers child views with a subtle vertical rise & fade in Modern theme.
     */
    fun ViewGroup.animateModernEntrance(settings: EngineSettingsManager?) {
        if (!context.isModernTheme() || settings?.reducedMotionEnabled?.value == true) return
        val maxItems = childCount.coerceAtMost(8)
        for (i in 0 until maxItems) {
            val child = getChildAt(i) ?: continue
            if (child.visibility != View.VISIBLE) continue
            child.animate().cancel()
            child.alpha = 0f
            child.translationY = 18f * resources.displayMetrics.density
            child.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(i * 32L)
                .setDuration(280L)
                .setInterpolator(entranceInterpolator)
                .start()
        }
    }

    /**
     * Starts a calm breathing vertical float animation on showcase sprites in Modern mode.
     */
    fun View.startModernFloat(settings: EngineSettingsManager?): ObjectAnimator? {
        if (!context.isModernTheme() || settings?.reducedMotionEnabled?.value == true) {
            translationY = 0f
            return null
        }
        val amp = 4.5f * resources.displayMetrics.density
        return ObjectAnimator.ofFloat(this, View.TRANSLATION_Y, -amp, amp).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            start()
        }
    }
}
