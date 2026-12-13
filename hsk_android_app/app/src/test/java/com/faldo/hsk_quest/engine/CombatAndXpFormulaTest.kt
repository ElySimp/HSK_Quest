package com.faldo.hsk_quest.engine

import com.faldo.hsk_quest.data.model.MonsterType
import com.faldo.hsk_quest.util.Constants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CombatAndXpFormulaTest {

    @Test
    fun xpCurve_isFastEarlyAndLogarithmicPastLevel100() {
        assertEquals(50, XpCalculator.xpToNextLevel(1))
        assertEquals(525, XpCalculator.xpToNextLevel(20))
        assertEquals(1725, XpCalculator.xpToNextLevel(100))

        val lv1000 = XpCalculator.xpToNextLevel(1_000)
        val lv1M = XpCalculator.xpToNextLevel(1_000_000)
        assertTrue(lv1000 in 2200..2400)
        assertTrue(lv1M in 3900..4200)
    }

    @Test
    fun applyXp_grantsEndlessDiamondsPastSoftCombatLevelCap() {
        val result = XpCalculator.applyXp(level = 999, xp = 0, gainedXp = 5000)
        assertTrue(result.level > Constants.SOFT_COMBAT_LEVEL_CAP)
        val endlessLevels = result.level - Constants.SOFT_COMBAT_LEVEL_CAP
        assertEquals(endlessLevels * Constants.ENDLESS_LEVEL_UP_DIAMONDS, result.prestigeDiamonds)
    }

    @Test
    fun damageCalculator_respectsNewStrDefDexCapsAndFloors() {
        assertEquals(25, DamageCalculator.baseDamage(10))

        // DEF reduction follows DEF / (DEF + 220): DEF 10 ~= 4.35%, monotonic and < 100%
        val def10 = DamageCalculator.defReductionRatio(10)
        val def1000 = DamageCalculator.defReductionRatio(1_000)
        assertTrue(def10 > 0.04 && def10 < 0.05)
        assertTrue(def1000 > 0.80 && def1000 < 0.85)

        // DEX crit multiplier asymptotic: 1.50 + 1.50 * (DEX / (DEX + 300))
        assertEquals(1.50, DamageCalculator.critMultiplier(0), 0.001)
        assertEquals(2.25, DamageCalculator.critMultiplier(300), 0.001)

        // Player damage hard-capped at 20% of monster max HP
        val cappedHit = DamageCalculator.playerDamageExact(
            statStr = 5000,
            statDex = 1000,
            monsterDef = 0,
            isCritical = true,
            monsterMaxHp = 100,
        )
        assertEquals(20.0, cappedHit, 0.01)

        // Monster damage floored at minimum 2 HP even at absurd DEF
        val minMonsterHit = DamageCalculator.monsterDamageExact(
            monsterDmg = 5,
            playerStatDef = 100_000,
            playerMaxHp = 5000,
            damageReductionPct = 50,
        )
        assertEquals(2.0, minMonsterHit, 0.01)

        // Max HP caps level growth at Lv 1000
        assertEquals(
            DamageCalculator.maxHp(statVit = 10, level = 1_000),
            DamageCalculator.maxHp(statVit = 10, level = 50_000),
        )
    }

    @Test
    fun economyAndLateAreaRewards_matchBalancedCurve() {
        assertEquals(1.50, Constants.DEATH_PENALTY_REWARD_MULTIPLIER, 0.001)
        val hsk7Base = MonsterStats.create(areaId = 7, type = MonsterType.NORMAL, index = 1)
        val hsk8Base = MonsterStats.create(areaId = 8, type = MonsterType.NORMAL, index = 1)
        val hsk9Base = MonsterStats.create(areaId = 9, type = MonsterType.NORMAL, index = 1)
        assertEquals(300, hsk7Base.xpReward)
        assertEquals(450, hsk8Base.xpReward)
        assertEquals(650, hsk9Base.xpReward)
    }
}
