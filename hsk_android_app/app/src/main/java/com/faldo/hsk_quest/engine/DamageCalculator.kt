package com.faldo.hsk_quest.engine

import com.faldo.hsk_quest.util.Constants
import kotlin.math.max
import kotlin.math.round

/**
 * Damage formulas. Kept in sync with backend app/services/combat.py.
 */
object DamageCalculator {

    /** Snap floating-point combat values to 1 decimal place (0.1 precision). */
    fun roundTenth(value: Double): Double = round(value * 10.0) / 10.0

    /** Format combat numbers cleanly: shows 1 decimal when fractional (e.g. 11.8), else integer (12). */
    fun formatDecimal(value: Double): String {
        val snapped = roundTenth(value)
        val tenths = round(snapped * 10.0).toLong()
        return if (tenths % 10L == 0L) {
            (tenths / 10L).toString()
        } else {
            String.format(java.util.Locale.US, "%.1f", snapped)
        }
    }

    /** Base damage = 15 + STR x 1. */
    fun baseDamage(statStr: Int): Int =
        Constants.BASE_DAMAGE + statStr.coerceAtLeast(0) * Constants.DAMAGE_PER_STR

    /** Asymptotic critical multiplier = 1.50 + 1.50 x (DEX / (DEX + 300)). */
    fun critMultiplier(statDex: Int): Double {
        val dex = statDex.coerceAtLeast(0).toDouble()
        return Constants.BASE_CRIT_MULTIPLIER + Constants.DEX_CURVE_BONUS * (dex / (dex + Constants.DEX_CURVE_SCALE))
    }

    /** Percentage defense reduction ratio in [0, 1): DEF / (DEF + 220). */
    fun defReductionRatio(statDef: Int): Double {
        val defense = statDef.coerceAtLeast(0).toDouble()
        return defense / (defense + Constants.DEF_CURVE_SCALE)
    }

    /**
     * Exact 0.1-precision player damage capped at 20% of [monsterMaxHp] per hit when supplied.
     */
    fun playerDamageExact(
        statStr: Int,
        statDex: Int,
        monsterDef: Int,
        isCritical: Boolean,
        hasDamageBoost: Boolean = false,
        damageBonusPct: Int = 0,
        critDamageBonusPct: Int = 0,
        firstStrikeBonusPct: Int = 0,
        monsterMaxHp: Int? = null,
    ): Double {
        val raw = max(1, baseDamage(statStr) - monsterDef.coerceAtLeast(0))
        var critMult = if (isCritical) critMultiplier(statDex) else 1.0
        if (isCritical && critDamageBonusPct > 0) {
            critMult += critDamageBonusPct / 100.0
        }
        val effectiveDmgPct = when {
            damageBonusPct > 0 -> damageBonusPct
            hasDamageBoost -> 15
            else -> 0
        }
        var petMult = 1.0 + (effectiveDmgPct / 100.0)
        if (firstStrikeBonusPct > 0) {
            petMult *= 1.0 + (firstStrikeBonusPct / 100.0)
        }
        val uncapped = roundTenth(max(0.1, raw * critMult * petMult))
        return if (monsterMaxHp != null && monsterMaxHp > 0) {
            val hitCap = max(1.0, roundTenth(monsterMaxHp * Constants.PLAYER_HIT_MAX_MONSTER_HP_RATIO))
            minOf(uncapped, hitCap)
        } else {
            uncapped
        }
    }

    /**
     * Damage dealt by the player to a monster (legacy Int signature retained for compatibility):
     */
    fun playerDamage(
        statStr: Int,
        statDex: Int,
        monsterDef: Int,
        isCritical: Boolean,
        hasDamageBoost: Boolean = false,
        damageBonusPct: Int = 0,
        critDamageBonusPct: Int = 0,
        firstStrikeBonusPct: Int = 0,
        monsterMaxHp: Int? = null,
    ): Int = playerDamageExact(
        statStr = statStr,
        statDex = statDex,
        monsterDef = monsterDef,
        isCritical = isCritical,
        hasDamageBoost = hasDamageBoost,
        damageBonusPct = damageBonusPct,
        critDamageBonusPct = critDamageBonusPct,
        firstStrikeBonusPct = firstStrikeBonusPct,
        monsterMaxHp = monsterMaxHp,
    ).toInt()

    /**
     * Exact 0.1-precision monster damage after percentage DEF reduction and pet reduction,
     * always floored at 2 HP so wrong answers remain meaningful.
     */
    fun monsterDamageExact(
        monsterDmg: Int,
        playerStatDef: Int,
        isUnderleveledBoss: Boolean = false,
        playerMaxHp: Int = 100,
        damageReductionPct: Int = 0,
        isBossEnraged: Boolean = false,
    ): Double {
        if (isUnderleveledBoss) {
            return playerMaxHp.toDouble()
        }
        val enrageMultiplier = if (isBossEnraged) 1.35 else 1.0
        val defFactor = 1.0 - defReductionRatio(playerStatDef)
        val clampedPetPct = damageReductionPct.coerceIn(0, 75)
        val petFactor = 1.0 - (clampedPetPct / 100.0)
        val raw = (monsterDmg * enrageMultiplier) * defFactor * petFactor
        return roundTenth(max(Constants.MONSTER_MIN_DAMAGE, raw))
    }

    /**
     * Damage dealt by a monster to the player (legacy Int signature retained for compatibility).
     */
    fun monsterDamage(
        monsterDmg: Int,
        playerStatDef: Int,
        isUnderleveledBoss: Boolean = false,
        playerMaxHp: Int = 100,
        damageReductionPct: Int = 0,
    ): Int = monsterDamageExact(
        monsterDmg = monsterDmg,
        playerStatDef = playerStatDef,
        isUnderleveledBoss = isUnderleveledBoss,
        playerMaxHp = playerMaxHp,
        damageReductionPct = damageReductionPct,
    ).toInt()

    /** Max HP = 100 + min(Level - 1, 999) x 5 + VIT x 5. */
    fun maxHp(statVit: Int, level: Int = 1): Int {
        val levelSteps = minOf(max(0, level - 1), Constants.SOFT_COMBAT_LEVEL_CAP - 1)
        return Constants.BASE_MAX_HP +
            levelSteps * Constants.HP_PER_LEVEL +
            statVit.coerceAtLeast(0) * Constants.HP_PER_VIT
    }

    /** Critical-hit answer window, extended by pet crit-window buffs. */
    fun critWindowMs(hasTimeExtender: Boolean, extraWindowMs: Long = 0L): Long =
        when {
            extraWindowMs > 0L -> Constants.CRIT_WINDOW_MS + extraWindowMs
            hasTimeExtender -> Constants.CRIT_WINDOW_TIME_EXTENDER_MS
            else -> Constants.CRIT_WINDOW_MS
        }
}
