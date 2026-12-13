package com.faldo.hsk_quest.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import com.faldo.hsk_quest.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Lightweight handcrafted pixel-art diorama backdrop with subtle hardware blur (API 31+)
 * and frosted scrim compatibility, designed to stay battery-friendly and crisp behind text.
 */
class PixelSceneBackdropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    enum class SceneType(val attrValue: Int) {
        SHOP(0),
        GACHA(1),
        SANCTUARY(2),
        QUESTS(3),
        SATCHEL(4),
        LEAGUE(5),
        DICTIONARY(6),
        LENS(7);

        companion object {
            fun fromAttr(value: Int): SceneType =
                entries.firstOrNull { it.attrValue == value } ?: SHOP
        }
    }

    var sceneType: SceneType = SceneType.SHOP
        set(value) {
            if (field != value) {
                field = value
                redrawPixelBuffer()
                invalidate()
            }
        }

    var reducedMotion: Boolean = false
        set(value) {
            field = value
            if (value) {
                stopTicker()
                framePhase = 0.35f
                redrawPixelBuffer()
                invalidate()
            } else {
                startTickerIfVisible()
            }
        }

    private var isHostPaused: Boolean = false
    private var framePhase: Float = 0f
    private var bufferBitmap: Bitmap? = null
    private var bufferCanvas: Canvas? = null
    private var gridW: Int = 34
    private var gridH: Int = 28

    private val pixelPaint = Paint().apply {
        isAntiAlias = false
        isFilterBitmap = false
    }
    private val rectPaint = Paint().apply {
        isAntiAlias = false
        style = Paint.Style.FILL
    }
    private val srcRect = Rect()
    private val dstRect = Rect()
    private val cornerRadiusPx = resources.displayMetrics.density * 22f

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!shouldAnimate()) return
            framePhase = (framePhase + PHASE_STEP) % 1.0f
            redrawPixelBuffer()
            invalidate()
            postDelayed(this, FRAME_DELAY_MS)
        }
    }

    init {
        attrs?.let { a ->
            val ta = context.obtainStyledAttributes(a, R.styleable.PixelSceneBackdropView)
            sceneType = SceneType.fromAttr(
                ta.getInt(R.styleable.PixelSceneBackdropView_pixelScene, 0)
            )
            ta.recycle()
        }

        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setRenderEffect(RenderEffect.createBlurEffect(4.2f, 4.2f, Shader.TileMode.CLAMP))
        }
    }

    fun setHostPaused(paused: Boolean) {
        isHostPaused = paused
        if (paused) stopTicker() else startTickerIfVisible()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startTickerIfVisible()
    }

    override fun onDetachedFromWindow() {
        stopTicker()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) startTickerIfVisible() else stopTicker()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        gridH = 26
        gridW = ((w.toFloat() / h.toFloat()) * gridH).roundToInt().coerceIn(24, 48)
        bufferBitmap?.recycle()
        bufferBitmap = Bitmap.createBitmap(gridW, gridH, Bitmap.Config.ARGB_8888)
        bufferCanvas = Canvas(bufferBitmap!!)
        srcRect.set(0, 0, gridW, gridH)
        dstRect.set(0, 0, w, h)
        redrawPixelBuffer()
        invalidateOutline()
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = bufferBitmap ?: return
        canvas.drawBitmap(bmp, srcRect, dstRect, pixelPaint)
    }

    private fun shouldAnimate(): Boolean =
        isAttachedToWindow && visibility == VISIBLE && !reducedMotion && !isHostPaused

    private fun startTickerIfVisible() {
        stopTicker()
        if (shouldAnimate()) {
            postDelayed(tickRunnable, FRAME_DELAY_MS)
        }
    }

    private fun stopTicker() {
        removeCallbacks(tickRunnable)
    }

    private fun redrawPixelBuffer() {
        val c = bufferCanvas ?: return
        when (sceneType) {
            SceneType.SHOP -> drawShopScene(c, gridW, gridH, framePhase)
            SceneType.GACHA -> drawGachaScene(c, gridW, gridH, framePhase)
            SceneType.SANCTUARY -> drawSanctuaryScene(c, gridW, gridH, framePhase)
            SceneType.QUESTS -> drawQuestsScene(c, gridW, gridH, framePhase)
            SceneType.SATCHEL -> drawSatchelScene(c, gridW, gridH, framePhase)
            SceneType.LEAGUE -> drawLeagueScene(c, gridW, gridH, framePhase)
            SceneType.DICTIONARY -> drawDictionaryScene(c, gridW, gridH, framePhase)
            SceneType.LENS -> drawLensScene(c, gridW, gridH, framePhase)
        }
    }

    // -------------------------------------------------------------------------
    // Pixel drawing helpers
    // -------------------------------------------------------------------------

    private fun fillBg(c: Canvas, w: Int, h: Int, topColor: Int, bottomColor: Int) {
        val steps = 4
        val slice = (h + steps - 1) / steps
        for (i in 0 until steps) {
            val f = i.toFloat() / (steps - 1).coerceAtLeast(1)
            rectPaint.color = blendColor(topColor, bottomColor, f)
            c.drawRect(0f, (i * slice).toFloat(), w.toFloat(), ((i + 1) * slice).toFloat(), rectPaint)
        }
    }

    private fun px(c: Canvas, x: Int, y: Int, color: Int, alpha: Int = 255) {
        if (alpha <= 0) return
        rectPaint.color = if (alpha >= 255) color else Color.argb(
            alpha,
            Color.red(color),
            Color.green(color),
            Color.blue(color),
        )
        c.drawRect(x.toFloat(), y.toFloat(), (x + 1).toFloat(), (y + 1).toFloat(), rectPaint)
    }

    private fun box(c: Canvas, x: Int, y: Int, w: Int, h: Int, color: Int, alpha: Int = 255) {
        if (w <= 0 || h <= 0 || alpha <= 0) return
        rectPaint.color = if (alpha >= 255) color else Color.argb(
            alpha,
            Color.red(color),
            Color.green(color),
            Color.blue(color),
        )
        c.drawRect(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat(), rectPaint)
    }

    private fun spark(c: Canvas, cx: Int, cy: Int, color: Int, radius: Int, alpha: Int) {
        px(c, cx, cy, Color.WHITE, alpha)
        for (r in 1..radius) {
            val a = (alpha * (1f - r * 0.28f)).roundToInt().coerceIn(0, 255)
            px(c, cx - r, cy, color, a)
            px(c, cx + r, cy, color, a)
            px(c, cx, cy - r, color, a)
            px(c, cx, cy + r, color, a)
        }
    }

    private fun blendColor(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        return Color.argb(
            255,
            (Color.red(a) + (Color.red(b) - Color.red(a)) * k).roundToInt(),
            (Color.green(a) + (Color.green(b) - Color.green(a)) * k).roundToInt(),
            (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k).roundToInt(),
        )
    }

    // -------------------------------------------------------------------------
    // 1. Market: Awning stall + swaying lantern + scholar buying -> coin cling!
    // -------------------------------------------------------------------------
    private fun drawShopScene(c: Canvas, w: Int, h: Int, p: Float) {
        fillBg(c, w, h, 0xFF281915.toInt(), 0xFF130E12.toInt())
        val cx = w / 2 + 2
        val floorY = h - 4

        // Scalloped red & amber market awning
        for (x in cx - 9..cx + 8) {
            val stripeColor = if (((x - cx) and 1) == 0) 0xFFD95B43.toInt() else 0xFFF2B857.toInt()
            box(c, x, 3, 1, 3, stripeColor)
            if ((x and 1) == 0) px(c, x, 6, stripeColor)
        }
        // Wooden pillars & counter
        box(c, cx - 8, 6, 1, floorY - 6, 0xFF6B4631.toInt())
        box(c, cx + 7, 6, 1, floorY - 6, 0xFF6B4631.toInt())
        box(c, cx - 7, floorY - 5, 14, 5, 0xFF8C5A3C.toInt())
        box(c, cx - 7, floorY - 5, 14, 1, 0xFFC88A55.toInt())

        // Swaying glowing shop lantern on right eaves
        val sway = (sin(p * 2 * PI) * 1.1).roundToInt()
        val lx = cx + 6 + sway
        px(c, lx, 6, 0xFF9C7B56.toInt())
        box(c, lx - 1, 7, 3, 3, 0xFFFFB74D.toInt())
        px(c, lx, 8, 0xFFFFF4C7.toInt())
        box(c, lx - 2, 6, 5, 5, 0xFFFFB74D.toInt(), 36)

        // Merchant behind counter
        val mx = cx + 2
        box(c, mx, floorY - 9, 3, 4, 0xFF45A29E.toInt())
        box(c, mx, floorY - 12, 3, 3, 0xFFF2D2B6.toInt())
        box(c, mx - 1, floorY - 13, 5, 1, 0xFFF4EFE6.toInt())

        // Traveler walking up to counter -> pays -> coin hops & clings!
        val shopperX = when {
            p < 0.35f -> (cx - 14 + ((p / 0.35f) * 8f)).roundToInt()
            p < 0.80f -> cx - 6
            else -> (cx - 6 - (((p - 0.80f) / 0.20f) * 8f)).roundToInt()
        }
        val bob = if (p < 0.35f || p >= 0.80f) (sin(p * 18 * PI) * 0.7).roundToInt() else 0
        box(c, shopperX, floorY - 4 + bob, 3, 4, 0xFF5CE1E6.toInt())
        box(c, shopperX, floorY - 7 + bob, 3, 3, 0xFFF5D5B8.toInt())
        box(c, shopperX, floorY - 8 + bob, 3, 1, 0xFF3A3E52.toInt())

        if (p in 0.36f..0.78f) {
            val k = (p - 0.36f) / 0.42f
            val coinY = (floorY - 7 - sin(k * PI) * 7.0).roundToInt()
            val coinX = cx - 2
            box(c, coinX, coinY, 2, 2, 0xFFFFD166.toInt())
            px(c, coinX, coinY, 0xFFFFF6C9.toInt())
            if (k in 0.25f..0.75f) {
                spark(c, coinX + 1, coinY - 2, 0xFFFFE082.toInt(), 2, (sin((k - 0.25f) * 2 * PI) * 230).roundToInt())
            }
        }
        // Cobble floor
        box(c, 0, floorY, w, h - floorY, 0xFF201A24.toInt())
    }

    // -------------------------------------------------------------------------
    // 2. Summon Shrine: Torii arch + orbiting jade-gold energy -> star burst!
    // -------------------------------------------------------------------------
    private fun drawGachaScene(c: Canvas, w: Int, h: Int, p: Float) {
        fillBg(c, w, h, 0xFF1D1536.toInt(), 0xFF0E0D1B.toInt())
        val cx = w / 2 + 1
        val cy = h / 2 + 1

        // Shrine archway
        box(c, cx - 9, 4, 18, 2, 0xFFB596F8.toInt())
        box(c, cx - 7, 7, 14, 1, 0xFF7D66C4.toInt())
        box(c, cx - 6, 6, 2, h - 9, 0xFF594994.toInt())
        box(c, cx + 4, 6, 2, h - 9, 0xFF594994.toInt())

        // Ambient glow behind altar orb
        box(c, cx - 4, cy - 4, 9, 9, 0xFF7C5CFF.toInt(), 50)
        val orbHover = (sin(p * 2 * PI) * 1.1).roundToInt()
        box(c, cx - 2, cy - 2 + orbHover, 4, 4, 0xFF5CE1E6.toInt())
        box(c, cx - 1, cy - 1 + orbHover, 2, 2, 0xFFF4EFE6.toInt())

        // Converging cosmic wisps -> radial star burst
        val burst = p > 0.72f
        if (!burst) {
            val k = p / 0.72f
            for (i in 0 until 6) {
                val angle = i * (PI / 3.0) + p * 4.0
                val dist = (1.0 - k) * 9.0 + 2.0
                val sx = (cx + cos(angle) * dist).roundToInt()
                val sy = (cy + sin(angle) * dist).roundToInt()
                px(c, sx, sy, if ((i and 1) == 0) 0xFF5CE1E6.toInt() else 0xFFFFD166.toInt(), 210)
            }
        } else {
            val k = (p - 0.72f) / 0.28f
            val alpha = ((1f - k) * 245).roundToInt().coerceIn(0, 255)
            spark(c, cx, cy + orbHover, 0xFFFFE082.toInt(), (1 + k * 4).roundToInt(), alpha)
            for (i in 0 until 4) {
                val angle = i * (PI / 2.0) + 0.78
                val dist = 3.0 + k * 7.5
                px(
                    c,
                    (cx + cos(angle) * dist).roundToInt(),
                    (cy + sin(angle) * dist).roundToInt(),
                    0xFFD4B5FF.toInt(),
                    alpha,
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // 3. Sanctuary: Moonlit bamboo garden + happy hopping spirit + pixel heart!
    // -------------------------------------------------------------------------
    private fun drawSanctuaryScene(c: Canvas, w: Int, h: Int, p: Float) {
        fillBg(c, w, h, 0xFF102826.toInt(), 0xFF0A1418.toInt())
        val groundY = h - 4
        val sway = (sin(p * 2 * PI) * 0.8).roundToInt()

        // Bamboo stalks left & right
        for (bx in listOf(3, 6, w - 5)) {
            box(c, bx, 6, 1, groundY - 6, 0xFF2E7D6B.toInt())
            px(c, bx + sway, 5, 0xFF48E5A8.toInt(), 180)
            px(c, bx + 1 + sway, 8, 0xFF48E5A8.toInt(), 160)
        }
        box(c, 0, groundY, w, 4, 0xFF14352F.toInt())

        // Cozy pixel spirit pet hopping
        val cx = w / 2 + 2
        val hop = -abs(sin(p * 4 * PI) * 2.4).roundToInt()
        box(c, cx - 2, groundY - 4 + hop, 5, 4, 0xFFF4EFE6.toInt()) // body
        px(c, cx - 2, groundY - 5 + hop, 0xFFF4EFE6.toInt()) // left ear
        px(c, cx + 2, groundY - 5 + hop, 0xFFF4EFE6.toInt()) // right ear
        px(c, cx - 1, groundY - 3 + hop, 0xFF151922.toInt()) // eye L
        px(c, cx + 1, groundY - 3 + hop, 0xFF151922.toInt()) // eye R
        px(c, cx + 3, groundY - 2 + hop + sway, 0xFF48E5A8.toInt()) // spirit tail

        // Floating pink pixel heart
        val heartK = (p * 1.4f) % 1.0f
        val hy = (groundY - 7 - heartK * 8f).roundToInt()
        val ha = ((1f - heartK) * 235).roundToInt().coerceIn(0, 255)
        val heartCol = 0xFFFF6E8B.toInt()
        px(c, cx - 1, hy, heartCol, ha)
        px(c, cx + 1, hy, heartCol, ha)
        box(c, cx - 1, hy + 1, 3, 1, heartCol, ha)
        px(c, cx, hy + 2, heartCol, ha)
    }

    // -------------------------------------------------------------------------
    // 4. Quests: Parchment scroll + writing feather quill -> checkmark & gem!
    // -------------------------------------------------------------------------
    private fun drawQuestsScene(c: Canvas, w: Int, h: Int, p: Float) {
        fillBg(c, w, h, 0xFF102438.toInt(), 0xFF0B111C.toInt())
        val cx = w / 2 + 2
        // Parchment scroll
        box(c, cx - 7, 5, 14, h - 9, 0xFFEFE4CC.toInt())
        box(c, cx - 8, 5, 16, 2, 0xFFC59B5F.toInt())
        box(c, cx - 8, h - 5, 16, 2, 0xFFC59B5F.toInt())

        // Progressive ink lines
        val row1Len = ((p * 2.4f).coerceIn(0f, 1f) * 9).roundToInt()
        val row2Len = (((p - 0.25f) * 2.4f).coerceIn(0f, 1f) * 8).roundToInt()
        box(c, cx - 5, 9, row1Len, 1, 0xFF475066.toInt())
        box(c, cx - 5, 12, row2Len, 1, 0xFF475066.toInt())

        // Animated golden quill
        val quillX = cx - 4 + (abs(sin(p * 3 * PI)) * 6.0).roundToInt()
        val quillY = if (p < 0.4f) 8 else 11
        px(c, quillX, quillY, 0xFFFFD166.toInt())
        px(c, quillX + 1, quillY - 1, 0xFFFFF4C7.toInt())
        px(c, quillX + 2, quillY - 2, 0xFF5CE1E6.toInt())

        // Jade checkmark lighting up + floating cyan gem
        if (p >= 0.55f) {
            px(c, cx - 4, 16, 0xFF48E5A8.toInt())
            px(c, cx - 3, 17, 0xFF48E5A8.toInt())
            px(c, cx - 2, 16, 0xFF48E5A8.toInt())
            px(c, cx - 1, 15, 0xFF48E5A8.toInt())

            val k = (p - 0.55f) / 0.45f
            val dy = (15 - k * 8f).roundToInt()
            val da = ((1f - k) * 240).roundToInt().coerceIn(0, 255)
            val dx = cx + 4
            px(c, dx, dy, 0xFF5CE1E6.toInt(), da)
            box(c, dx - 1, dy + 1, 3, 1, 0xFF9DF7FA.toInt(), da)
            px(c, dx, dy + 2, 0xFF5CE1E6.toInt(), da)
        }
    }

    // -------------------------------------------------------------------------
    // 5. Satchel: Explorer chest opening -> steaming baozi bowl & curling wisps!
    // -------------------------------------------------------------------------
    private fun drawSatchelScene(c: Canvas, w: Int, h: Int, p: Float) {
        fillBg(c, w, h, 0xFF281916.toInt(), 0xFF120D0D.toInt())
        val cx = w / 2 + 2
        val baseY = h - 4

        // Satchel / provision chest body
        box(c, cx - 7, baseY - 6, 14, 6, 0xFF7D4B32.toInt())
        box(c, cx - 6, baseY - 5, 12, 1, 0xFFF2B857.toInt())
        // Hinged lid popping open smoothly
        val lidLift = (sin(p * PI) * 2.5).roundToInt()
        box(c, cx - 7, baseY - 8 - lidLift, 14, 2, 0xFF9E6142.toInt())

        // Steaming bowl rising gently
        val lift = (sin(p * 2 * PI) * 1.2).roundToInt()
        val bowlY = baseY - 9 + lift
        box(c, cx - 3, bowlY, 6, 2, 0xFF48E5A8.toInt()) // jade bowl
        box(c, cx - 2, bowlY - 2, 4, 2, 0xFFF7F0E4.toInt()) // warm bun

        // Rising curling pixel steam wisps
        for (i in 0 until 3) {
            val k = (p + i * 0.33f) % 1.0f
            val sy = (bowlY - 3 - k * 7f).roundToInt()
            val sx = cx - 2 + i * 2 + (sin(k * 4 * PI) * 0.9).roundToInt()
            val sa = ((1f - k) * 200).roundToInt().coerceIn(0, 255)
            px(c, sx, sy, 0xFFF4EFE6.toInt(), sa)
        }
    }

    // -------------------------------------------------------------------------
    // 6. League: 3-step Champion Podium + floating golden crown + confetti!
    // -------------------------------------------------------------------------
    private fun drawLeagueScene(c: Canvas, w: Int, h: Int, p: Float) {
        fillBg(c, w, h, 0xFF2A2112.toInt(), 0xFF12100E.toInt())
        val cx = w / 2 + 2
        val baseY = h - 3

        // 3-step podium (#2 left, #1 center, #3 right)
        box(c, cx - 8, baseY - 5, 4, 5, 0xFF9FB0C7.toInt())
        box(c, cx - 2, baseY - 8, 5, 8, 0xFFFFD166.toInt())
        box(c, cx + 5, baseY - 4, 4, 4, 0xFFCD7F32.toInt())

        // Bobbing pixel crown above #1
        val bob = (sin(p * 2 * PI) * 1.2).roundToInt()
        val cy = baseY - 12 + bob
        px(c, cx - 2, cy - 1, 0xFFFFF4C7.toInt())
        px(c, cx, cy - 2, 0xFFFFF4C7.toInt())
        px(c, cx + 2, cy - 1, 0xFFFFF4C7.toInt())
        box(c, cx - 2, cy, 5, 2, 0xFFFFC145.toInt())

        // Falling pixel confetti glints
        val colors = intArrayOf(0xFFFFD166.toInt(), 0xFF5CE1E6.toInt(), 0xFF48E5A8.toInt())
        for (i in 0 until 6) {
            val k = (p + i * 0.17f) % 1.0f
            val x = cx - 8 + ((i * 5 + (k * 3).roundToInt()) % 17)
            val y = 2 + (k * (h - 7)).roundToInt()
            px(c, x, y, colors[i % colors.size], 200)
        }
    }

    // -------------------------------------------------------------------------
    // 7. Dictionary: Open calligraphy tome + ink brush + 4 tone-color sparks!
    // -------------------------------------------------------------------------
    private fun drawDictionaryScene(c: Canvas, w: Int, h: Int, p: Float) {
        fillBg(c, w, h, 0xFF141B30.toInt(), 0xFF0C0F18.toInt())
        val cx = w / 2 + 3
        val by = h - 13

        // Open dual-page tome
        box(c, cx - 10, by, 9, 8, 0xFFEBE4D6.toInt())
        box(c, cx + 1, by, 9, 8, 0xFFF4EFE6.toInt())
        box(c, cx - 1, by, 2, 9, 0xFF5A6582.toInt())
        // Left page faint text bars
        box(c, cx - 8, by + 2, 5, 1, 0xFF7B879E.toInt())
        box(c, cx - 8, by + 4, 6, 1, 0xFF7B879E.toInt())
        box(c, cx - 8, by + 6, 4, 1, 0xFF7B879E.toInt())

        // Calligraphy brush sweeping across right page
        val strokeProg = (sin(p * 2 * PI) * 2.5 + 2.5).roundToInt()
        box(c, cx + 3, by + 3, strokeProg.coerceAtMost(5), 1, 0xFF2A3142.toInt())
        val brushX = cx + 3 + strokeProg
        px(c, brushX, by + 2, 0xFFFFD166.toInt())
        px(c, brushX + 1, by + 1, 0xFFA67C52.toInt())

        // 4 Mandarin tone sparks floating up (crimson, jade, sky, violet)
        val toneColors = intArrayOf(
            0xFFFF6B7A.toInt(),
            0xFF48E5A8.toInt(),
            0xFF5CE1E6.toInt(),
            0xFFB596F8.toInt(),
        )
        for (i in 0 until 4) {
            val k = (p + i * 0.25f) % 1.0f
            val sx = cx - 6 + i * 4
            val sy = (by - 1 - k * 8f).roundToInt()
            val sa = ((1f - k) * 230).roundToInt().coerceIn(0, 255)
            px(c, sx, sy, toneColors[i], sa)
        }
    }

    // -------------------------------------------------------------------------
    // 8. Hanzi Lens: Viewfinder brackets around pixel "中" + scanning laser!
    // -------------------------------------------------------------------------
    private fun drawLensScene(c: Canvas, w: Int, h: Int, p: Float) {
        fillBg(c, w, h, 0xFF0E2424.toInt(), 0xFF091216.toInt())
        val cx = w / 2 + 3
        val cy = h / 2

        // Crisp pixel Hanzi "中" in center
        val lockFlash = p in 0.42f..0.56f
        val hanziColor = if (lockFlash) 0xFF48E5A8.toInt() else 0xFFF4EFE6.toInt()
        box(c, cx - 3, cy - 2, 7, 4, hanziColor)
        box(c, cx - 2, cy - 1, 2, 2, 0xFF0C1A1C.toInt())
        box(c, cx + 1, cy - 1, 2, 2, 0xFF0C1A1C.toInt())
        box(c, cx, cy - 4, 1, 9, hanziColor)

        // Pulsing cyan viewfinder brackets
        val pulse = if (lockFlash) 1 else 0
        val bracketCol = if (lockFlash) 0xFF48E5A8.toInt() else 0xFF5CE1E6.toInt()
        val bx0 = cx - 7 + pulse
        val bx1 = cx + 7 - pulse
        val by0 = cy - 6 + pulse
        val by1 = cy + 6 - pulse
        // Top-left & top-right
        box(c, bx0, by0, 3, 1, bracketCol)
        box(c, bx0, by0, 1, 3, bracketCol)
        box(c, bx1 - 2, by0, 3, 1, bracketCol)
        box(c, bx1, by0, 1, 3, bracketCol)
        // Bottom-left & bottom-right
        box(c, bx0, by1, 3, 1, bracketCol)
        box(c, bx0, by1 - 2, 1, 3, bracketCol)
        box(c, bx1 - 2, by1, 3, 1, bracketCol)
        box(c, bx1, by1 - 2, 1, 3, bracketCol)

        // Horizontal sweeping scanner beam
        val scanY = by0 + (abs(sin(p * PI)) * (by1 - by0)).roundToInt()
        box(c, bx0 + 1, scanY, (bx1 - bx0) - 1, 1, 0xFF5CE1E6.toInt(), 170)
    }

    private companion object {
        const val FRAME_DELAY_MS = 72L // ~14 fps smooth pixel motion, super light on CPU
        const val PHASE_STEP = 0.022f
    }
}
