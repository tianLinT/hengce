import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_comparison as comparison


def config():
    return {"min_events": 20, "min_securities": 10, "min_months": 5, "seed": 19, "resamples": 500}


class ResearchComparisonTest(unittest.TestCase):
    def test_common_month_shocks_do_not_disappear_in_stock_only_interval(self):
        rows = [{"security_id": security, "observation_date": f"2025-{month:02d}-01", "delta_pct": value}
                for month, value in enumerate((-10, -10, 0, 10, 10), 1) for security in range(1, 11)]
        result = comparison.paired_summary(rows, 50, config())
        self.assertAlmostEqual(0, result["security_equal_delta_pct"])
        self.assertEqual([0, 0], result["security_block_interval_pct"])
        self.assertLess(result["month_block_interval_pct"][0], 0)
        self.assertGreater(result["month_block_interval_pct"][1], 0)
        self.assertEqual(result, comparison.paired_summary(rows, 50, config()))

    def test_small_or_partially_unknown_pairs_keep_original_denominator(self):
        rows = [{"security_id": 1, "observation_date": "2025-01-01", "delta_pct": 5}]
        result = comparison.paired_summary(rows, 10, config())
        self.assertEqual(0.1, result["coverage"])
        self.assertEqual("INSUFFICIENT_SUPPORT", result["status"])
        self.assertIsNone(result["month_block_interval_pct"])


if __name__ == "__main__":
    unittest.main()
