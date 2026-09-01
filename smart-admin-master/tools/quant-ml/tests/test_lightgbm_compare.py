import sys
import unittest
from pathlib import Path
from types import SimpleNamespace

import numpy as np

TOOL_DIR = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOL_DIR))

import compare_lightgbm_challenger as comparison
import train_ridge_challenger as ridge


class LightgbmComparisonTest(unittest.TestCase):
    def test_identical_walk_forward_windows_produce_both_models(self):
        random = np.random.default_rng(42)
        day_count = 15
        samples_per_day = 250
        trade_dates = np.repeat(np.arange(730000, 730000 + day_count), samples_per_day)
        features = random.normal(size=(len(trade_dates), len(ridge.FEATURE_NAMES)))
        labels = features[:, 0] * 0.05 + random.normal(scale=0.01, size=len(trade_dates))
        samples = ridge.PackedSamples(
            trade_dates=trade_dates.astype(np.int32),
            features=features,
            labels=labels,
            industry_count=25,
            historical_industry_sample_count=len(trade_dates),
            current_industry_fallback_sample_count=0,
            industry_classifications=["测试行业"],
        )
        args = SimpleNamespace(
            train_days=5,
            embargo_days=1,
            validation_days=3,
            step_days=3,
            min_cross_section=30,
            recent_window_count=2,
            alpha=10.0,
            n_estimators=5,
            learning_rate=0.05,
            num_leaves=15,
            min_child_samples=20,
            threads=1,
        )

        windows, ridge_predictions, lightgbm_predictions, oos_labels, importance = (
            comparison.walk_forward_compare(samples, args)
        )

        self.assertEqual(3, len(windows))
        self.assertEqual(len(oos_labels), len(ridge_predictions))
        self.assertEqual(len(oos_labels), len(lightgbm_predictions))
        self.assertEqual(len(ridge.FEATURE_NAMES), len(importance))
        self.assertIn("ridge", windows[0])
        self.assertIn("lightgbm", windows[0])


if __name__ == "__main__":
    unittest.main()
