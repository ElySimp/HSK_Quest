package com.faldo.hsk_quest.ui.theme

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.ColorUtils

/**
 * Extracts artwork-driven accent colors from Pet/Spirit bitmaps and HSK Realms,
 * clamping HSL saturation and lightness into a readable dark-UI-safe luminous range.
 */
object AmbientColorExtractor {

    /**
     * Extracts a vibrant yet dark-UI-safe accent color from [bitmap], or returns null
     * when the bitmap is empty or lacks chromatic pixels.
     */
    fun extractAccentFromBitmap(bitmap: Bitmap?): Int? {
        if (bitmap == null || bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return null
        }

        val w = bitmap.width
        val h = bitmap.height
        val stepX = (w / 24).coerceAtLeast(1)
        val stepY = (h / 24).coerceAtLeast(1)

        var rSum = 0.0
        var gSum = 0.0
        var bSum = 0.0
        var weightSum = 0.0
        val hsl = FloatArray(3)

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bitmap.getPixel(x, y)
                val alpha = Color.alpha(px)
                if (alpha >= 160) {
                    ColorUtils.colorToHSL(px, hsl)
                    val sat = hsl[1]
                    val lum = hsl[2]
                    if (sat > 0.18f && lum in 0.14f..0.88f) {
                        val weight = (sat * 1.4f + (1f - kotlin.math.abs(lum - 0.55f))).toDouble()
                        rSum += Color.red(px) * weight
                        gSum += Color.green(px) * weight
                        bSum += Color.blue(px) * weight
                        weightSum += weight
                    }
                }
                x += stepX
            }
            y += stepY
        }

        if (weightSum <= 0.0) return null
        val avgR = (rSum / weightSum).toInt().coerceIn(0, 255)
        val avgG = (gSum / weightSum).toInt().coerceIn(0, 255)
        val avgB = (bSum / weightSum).toInt().coerceIn(0, 255)
        return clampDarkSafeAccent(Color.rgb(avgR, avgG, avgB))
    }

    /**
     * Clamps any RGB color into a luminous pastel-rich accent suitable for dark obsidian glass.
     */
    fun clampDarkSafeAccent(color: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[1] = hsl[1].coerceIn(0.45f, 0.74f)
        hsl[2] = hsl[2].coerceIn(0.56f, 0.70f)
        return ColorUtils.HSLToColor(hsl)
    }

    /**
     * Derives a harmonious secondary glow hue shifted slightly in hue space for multi-blob depth.
     */
    fun deriveSecondaryGlow(primaryAccent: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(primaryAccent, hsl)
        hsl[0] = (hsl[0] + 38f) % 360f
        hsl[1] = (hsl[1] * 0.9f).coerceIn(0.35f, 0.68f)
        hsl[2] = hsl[2].coerceIn(0.48f, 0.64f)
        return ColorUtils.HSLToColor(hsl)
    }

    fun colorForPetType(petType: String?): Int {
        val clean = petType?.trim()?.lowercase().orEmpty()
        return when {
            "dragon" in clean || "qinglong" in clean -> 0xFF5EEAD4.toInt()
            "phoenix" in clean || "vermilion" in clean || "fire" in clean -> 0xFFFF8A65.toInt()
            "qilin" in clean || "golden" in clean -> 0xFFF3C669.toInt()
            "fox" in clean || "lunar" in clean -> 0xFFC084FC.toInt()
            "tortoise" in clean || "xuanwu" in clean -> 0xFF60A5FA.toInt()
            "tiger" in clean || "baihu" in clean -> 0xFFE2E8F0.toInt()
            "jade" in clean || "bunny" in clean || "bamboo" in clean -> 0xFF6EE7B7.toInt()
            else -> 0xFFD4AF6A.toInt()
        }
    }

    fun colorForRarity(rarity: String?): Int {
        return when (rarity?.trim()?.lowercase()) {
            "secret" -> 0xFFFF6B7A.toInt()
            "legendary" -> 0xFFF4C86A.toInt()
            "epic" -> 0xFFC084FC.toInt()
            "rare" -> 0xFF60A5FA.toInt()
            else -> 0xFF5EEAD4.toInt()
        }
    }

    fun colorForRealm(areaId: Int): Int {
        return when (areaId) {
            1 -> 0xFF5EEAD4.toInt() // Bamboo Grove — Emerald Mist
            2 -> 0xFF60A5FA.toInt() // Cloud Pavilion — Mist Sky
            3 -> 0xFFF5B971.toInt() // Lantern Market — Warm Amber
            4 -> 0xFFFF7A7A.toInt() // Crimson Citadel — Ember Rose
            5 -> 0xFF818CF8.toInt() // Starlight Ridge — Indigo
            6 -> 0xFF38BDF8.toInt() // Jade Sea — Sapphire
            7 -> 0xFFC084FC.toInt() // Kunlun Peak — Amethyst
            8 -> 0xFFF472B6.toInt() // Phoenix Sanctum — Magenta Glow
            else -> 0xFFA78BFA.toInt() // Primal Void — Cosmic Violet
        }
    }
}
