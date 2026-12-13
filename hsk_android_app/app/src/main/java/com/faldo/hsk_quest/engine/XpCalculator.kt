package com.faldo.hsk_quest.engine

import com.faldo.hsk_quest.util.Constants
import kotlin.math.ln

/**
 * XP curve and level-up math. Must stay in sync with backend combat.xp_to_next_level().
 */
object XpCalculator {

    /**
     * Fast early-game XP curve with smooth logarithmic tail past Lv 100 so Lv 1,000+ remains reachable.
     */
    fun xpToNextLevel(level: Int): Int {
        val lvl = level.coerceAtLeast(1)
        return when {
            lvl <= 20 -> 50 + (lvl - 1) * 25
            lvl <= 100 -> 525 + (lvl - 20) * 15
            else -> 1725 + (250.0 * ln(lvl / 100.0)).toInt()
        }
    }

    data class LevelResult(val level: Int, val xp: Int, val levelsGained: Int, val prestigeDiamonds: Int = 0)

    /**
     * Applies [gainedXp] to the current level/xp, rolling over as many levels as needed.
     */
    fun applyXp(level: Int, xp: Int, gainedXp: Int): LevelResult {
        var newLevel = level.coerceAtLeast(1)
        var newXp = xp + gainedXp.coerceAtLeast(0)
        var gained = 0
        var prestigeDiamonds = 0
        while (newXp >= xpToNextLevel(newLevel)) {
            newXp -= xpToNextLevel(newLevel)
            newLevel++
            gained++
            if (newLevel > Constants.SOFT_COMBAT_LEVEL_CAP) {
                prestigeDiamonds += Constants.ENDLESS_LEVEL_UP_DIAMONDS
            }
        }
        return LevelResult(newLevel, newXp, gained, prestigeDiamonds)
    }

    /** Progress toward the next level in [0, 100]. */
    fun progressPercent(level: Int, xp: Int): Int {
        val needed = xpToNextLevel(level)
        if (needed <= 0) return 0
        return ((xp.toDouble() / needed) * 100).toInt().coerceIn(0, 100)
    }
}
