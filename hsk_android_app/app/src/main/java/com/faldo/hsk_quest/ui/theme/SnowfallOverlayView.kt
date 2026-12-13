package com.faldo.hsk_quest.ui.theme

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Lightweight, touch-transparent ambient snowfall overlay that drifts gently from the top
 * edge of the screen downward without blocking taps or cluttering UI text.
 */
class SnowfallOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private data class Flake(
        var x: Float,
        var y: Float,
        var radiusPx: Float,
        var speedPxPerSec: Float,
        var swayAmpPx: Float,
        var swayFreqRadPerSec: Float,
        var phaseRad: Float,
        var baseAlpha: Float,
    )

    private val density = resources.displayMetrics.density
    private val rng = Random(System.currentTimeMillis())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFEAF2FF.toInt()
        style = Paint.Style.FILL
    }
    private val flakes = ArrayList<Flake>(FLAKE_COUNT)

    private var active = false
    private var running = false
    private var lastFrameNanos = 0L
    private var elapsedSec = 0f

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.nanoTime()
            val dt = if (lastFrameNanos == 0L) {
                0.016f
            } else {
                ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            }
            lastFrameNanos = now
            step(dt)
            invalidate()
            if (running) {
                postOnAnimation(this)
            }
        }
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /**
     * Enables or disables top-down snowfall with a smooth fade and automatic loop management.
     */
    fun setSnowActive(enable: Boolean) {
        if (active == enable) {
            if (enable && !running && isAttachedToWindow && windowVisibility == VISIBLE) {
                startLoop()
            }
            return
        }
        active = enable
        animate().cancel()
        if (enable) {
            if (width > 0 && height > 0) {
                resetFlakesAboveTop(width.toFloat(), height.toFloat())
            } else {
                flakes.clear()
            }
            alpha = 0f
            visibility = VISIBLE
            animate()
                .alpha(1f)
                .setDuration(280L)
                .start()
            startLoop()
        } else {
            animate()
                .alpha(0f)
                .setDuration(200L)
                .withEndAction {
                    if (!active) {
                        stopLoop()
                        visibility = GONE
                    }
                }
                .start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0 && active && flakes.isEmpty()) {
            resetFlakesAboveTop(w.toFloat(), h.toFloat())
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (active && windowVisibility == VISIBLE) {
            startLoop()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && active) {
            startLoop()
        } else {
            stopLoop()
        }
    }

    override fun onDetachedFromWindow() {
        animate().cancel()
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (!active || flakes.isEmpty() || height <= 0) return
        val h = height.toFloat()
        val topFadeEdge = h * 0.06f
        val bottomFadeStart = h * 0.86f
        val bottomFadeSpan = (h - bottomFadeStart).coerceAtLeast(1f)

        for (i in 0 until flakes.size) {
            val f = flakes[i]
            if (f.y < -f.radiusPx * 2f || f.y > h + f.radiusPx * 2f) continue

            val topFactor = if (f.y < topFadeEdge) {
                ((f.y + f.radiusPx) / (topFadeEdge + f.radiusPx)).coerceIn(0f, 1f)
            } else {
                1f
            }
            val bottomFactor = if (f.y > bottomFadeStart) {
                (1f - (f.y - bottomFadeStart) / bottomFadeSpan).coerceIn(0f, 1f)
            } else {
                1f
            }
            val drawAlpha = (f.baseAlpha * topFactor * bottomFactor * 255f).toInt().coerceIn(0, 255)
            if (drawAlpha <= 1) continue

            val driftX = sin(elapsedSec * f.swayFreqRadPerSec + f.phaseRad) * f.swayAmpPx
            paint.alpha = drawAlpha
            canvas.drawCircle(f.x + driftX, f.y, f.radiusPx, paint)
        }
    }

    private fun startLoop() {
        if (running || !active || !isAttachedToWindow) return
        running = true
        lastFrameNanos = 0L
        postOnAnimation(frameRunnable)
    }

    private fun stopLoop() {
        running = false
        lastFrameNanos = 0L
        removeCallbacks(frameRunnable)
    }

    private fun resetFlakesAboveTop(w: Float, h: Float) {
        flakes.clear()
        for (i in 0 until FLAKE_COUNT) {
            val layer = i % 3
            val spec = createFlakeForLayer(layer, w)
            // Distribute initial spawn vertically above the top edge so snow enters gradually.
            val staggerFraction = (i + rng.nextFloat()) / FLAKE_COUNT.toFloat()
            spec.y = -(spec.radiusPx * 2f) - staggerFraction * (h * 1.15f)
            flakes.add(spec)
        }
    }

    private fun step(dt: Float) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (flakes.isEmpty()) {
            resetFlakesAboveTop(w, h)
        }
        elapsedSec += dt
        for (i in 0 until flakes.size) {
            val f = flakes[i]
            f.y += f.speedPxPerSec * dt
            if (f.y > h + f.radiusPx * 2f) {
                f.x = rng.nextFloat() * w
                f.y = -(f.radiusPx * 2f) - rng.nextFloat() * (40f * density)
                f.phaseRad = rng.nextFloat() * (2f * PI.toFloat())
            }
        }
    }

    private fun createFlakeForLayer(layer: Int, widthPx: Float): Flake {
        val radiusDp: Float
        val speedDp: Float
        val swayDp: Float
        val alpha: Float
        when (layer) {
            0 -> {
                radiusDp = 1.2f + rng.nextFloat() * 0.4f
                speedDp = 26f + rng.nextFloat() * 10f
                swayDp = 6f + rng.nextFloat() * 3f
                alpha = 0.14f + rng.nextFloat() * 0.08f
            }
            1 -> {
                radiusDp = 1.8f + rng.nextFloat() * 0.5f
                speedDp = 36f + rng.nextFloat() * 12f
                swayDp = 8f + rng.nextFloat() * 4f
                alpha = 0.22f + rng.nextFloat() * 0.08f
            }
            else -> {
                radiusDp = 2.5f + rng.nextFloat() * 0.5f
                speedDp = 46f + rng.nextFloat() * 12f
                swayDp = 10f + rng.nextFloat() * 4f
                alpha = 0.28f + rng.nextFloat() * 0.10f
            }
        }
        return Flake(
            x = rng.nextFloat() * widthPx,
            y = -radiusDp * density * 2f,
            radiusPx = radiusDp * density,
            speedPxPerSec = speedDp * density,
            swayAmpPx = swayDp * density,
            swayFreqRadPerSec = 0.9f + rng.nextFloat() * 0.7f,
            phaseRad = rng.nextFloat() * (2f * PI.toFloat()),
            baseAlpha = alpha,
        )
    }

    companion object {
        private const val FLAKE_COUNT = 26
    }
}
