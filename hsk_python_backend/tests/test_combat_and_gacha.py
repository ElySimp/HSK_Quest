"""Unit tests for rebalanced combat math, endless scaling, and gacha rates/dupes."""
import unittest

from app.routers.gacha import DUPLICATE_REWARDS
from app.schemas.gacha import GachaRatesResponse
from app.services.combat import (
    ENDLESS_LEVEL_UP_DIAMONDS,
    SOFT_COMBAT_LEVEL_CAP,
    calculate_base_damage,
    calculate_critical_multiplier,
    calculate_def_reduction_ratio,
    calculate_final_damage,
    calculate_max_hp,
    calculate_monster_damage,
    xp_to_next_level,
)


class CombatAndGachaTests(unittest.TestCase):
    def test_xp_curve_fast_early_and_logarithmic_tail(self) -> None:
        self.assertEqual(xp_to_next_level(1), 50)
        self.assertEqual(xp_to_next_level(20), 525)
        self.assertEqual(xp_to_next_level(100), 1725)
        self.assertGreater(xp_to_next_level(1000), 2200)
        self.assertLess(xp_to_next_level(1_000_000), 4200)
        self.assertEqual(SOFT_COMBAT_LEVEL_CAP, 1000)
        self.assertEqual(ENDLESS_LEVEL_UP_DIAMONDS, 15)

    def test_combat_formulas_and_caps(self) -> None:
        self.assertEqual(calculate_base_damage(10), 25)
        self.assertAlmostEqual(calculate_critical_multiplier(0), 1.50, places=3)
        self.assertAlmostEqual(calculate_critical_multiplier(300), 2.25, places=3)

        def10 = calculate_def_reduction_ratio(10)
        self.assertTrue(0.04 < def10 < 0.05)

        capped_hit = calculate_final_damage(
            stat_str=5000,
            stat_dex=1000,
            monster_def=0,
            is_critical=True,
            monster_max_hp=100,
        )
        self.assertEqual(capped_hit, 20)

        min_monster_hit = calculate_monster_damage(monster_base_dmg=5, player_stat_def=100_000)
        self.assertEqual(min_monster_hit, 2)

        self.assertEqual(calculate_max_hp(10, level=1000), calculate_max_hp(10, level=1_000_000))

    def test_gacha_rates_dupes_and_spotlight(self) -> None:
        rates = GachaRatesResponse()
        self.assertAlmostEqual(rates.secret_rate, 0.0001, places=5)
        self.assertAlmostEqual(rates.legendary_rate, 0.005, places=5)
        self.assertAlmostEqual(rates.epic_rate, 0.05, places=5)
        self.assertAlmostEqual(rates.rare_rate, 0.165, places=5)
        self.assertAlmostEqual(rates.common_rate, 0.7799, places=5)

        self.assertEqual(DUPLICATE_REWARDS["common"], (30, 0))
        self.assertEqual(DUPLICATE_REWARDS["rare"], (90, 0))
        self.assertEqual(DUPLICATE_REWARDS["epic"], (200, 0))
        self.assertEqual(DUPLICATE_REWARDS["legendary"], (0, 400))
        self.assertEqual(DUPLICATE_REWARDS["secret"], (0, 1500))


if __name__ == "__main__":
    unittest.main()
