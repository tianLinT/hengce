import copy
import math
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_calibration as calibration


def config():
    return {"event": "DIRECTION_POSITIVE", "horizon": 20,
            "prior": {"source": "DEVELOPMENT_ONLY", "label_end": "2023-12-01", "alpha": 1, "beta": 1},
            "bin_edges": [0, 50, 100], "min_events": 20, "min_securities": 10, "min_months": 5, "seed": 19}


def rows(year=2024):
    return [{"security_id": security, "observation_date": f"{year}-{month:02d}-01",
             "label_date": f"{year}-{month + 1:02d}-01", "event": "DIRECTION_POSITIVE", "horizon": 20,
             "signal": 25 if security <= 5 else 75, "outcome": int(month > 2)}
            for month in range(1, 6) for security in range(1, 21)]


class ResearchCalibrationTest(unittest.TestCase):
    def test_eight_wins_are_smoothed_but_not_published_as_probability(self):
        data = rows()[:8]
        for row in data:
            row["outcome"] = 1
            row["signal"] = 25
        model = calibration.fit(data, config())
        item = model["bins"][0]
        self.assertEqual(1, item["raw_hit_rate"])
        self.assertAlmostEqual(0.9, item["regularized_research_rate"])
        self.assertIsNone(item["probability"])
        self.assertIsNone(item["security_block_interval"])
        self.assertFalse(model["formal_allowed"])

    def test_complete_support_yields_reproducible_research_intervals(self):
        data = rows()
        for row in data:
            row["signal"] = 75
        model = calibration.fit(data, config())
        self.assertEqual(model, calibration.fit(list(reversed(data)), config()))
        item = model["bins"][1]
        self.assertEqual("RESEARCH_ESTIMATE", item["status"])
        self.assertLess(item["month_block_interval"][0], item["month_block_interval"][1])
        # Each stock's history is identical; month blocks capture the common shock.
        self.assertAlmostEqual(item["security_block_interval"][0], item["security_block_interval"][1])

    def test_repeated_security_does_not_gain_more_weight_in_smoothed_point_estimate(self):
        data = rows()
        original = calibration.regularized_rate(data, 1, 1)
        duplicated_security = [dict(row, observation_date=row["observation_date"][:-2] + "02")
                               for row in data if row["security_id"] == 1]
        self.assertAlmostEqual(original, calibration.regularized_rate(data + duplicated_security, 1, 1))

    def test_duplicates_mixed_events_and_unknown_outcomes_are_rejected(self):
        for kind in ("duplicate", "event", "outcome"):
            data = rows()
            if kind == "duplicate":
                data.append(dict(data[0]))
            elif kind == "event":
                data[0]["event"] = "INDUSTRY_EXCESS_POSITIVE"
            else:
                data[0]["outcome"] = None
            with self.subTest(kind=kind), self.assertRaises(ValueError):
                calibration.fit(data, config())

    def test_prior_overlap_and_nonfinite_signals_fail(self):
        changed = config()
        changed["prior"]["label_end"] = "2024-01-01"
        with self.assertRaisesRegex(ValueError, "先验标签"):
            calibration.fit(rows(), changed)
        data = rows()
        data[0]["signal"] = float("nan")
        with self.assertRaises(ValueError):
            calibration.fit(data, config())

    def test_evaluation_reports_missing_coverage_on_same_and_full_samples(self):
        model = calibration.fit(rows(), config())
        report = calibration.evaluate(model, rows(2025))
        self.assertEqual(100, report["total"])
        self.assertEqual(75, report["scored"])
        self.assertAlmostEqual(0.75, report["coverage"])
        self.assertEqual(25, report["excluded"]["INSUFFICIENT_CALIBRATION_SUPPORT"])
        self.assertTrue(math.isfinite(report["log_loss"]))
        self.assertFalse(report["formal_allowed"])

    def test_holdout_outcomes_do_not_refit_frozen_bins(self):
        model = calibration.fit(rows(), config())
        frozen = copy.deepcopy(model)
        data = rows(2025)
        calibration.evaluate(model, data)
        for row in data:
            row["outcome"] = 1 - row["outcome"]
        calibration.evaluate(model, data)
        self.assertEqual(frozen, model)

    def test_label_overlap_and_artifact_modification_fail_closed(self):
        model = calibration.fit(rows(), config())
        with self.assertRaisesRegex(ValueError, "标签重叠"):
            calibration.evaluate(model, rows())
        model["bins"][1]["probability"] = 0.99
        with self.assertRaisesRegex(ValueError, "模型指纹"):
            calibration.evaluate(model, rows(2025))

    def test_security_equal_metric_does_not_allow_frequent_stock_to_dominate(self):
        training = rows()
        for row in training:
            row["signal"] = 75
        model = calibration.fit(training, config())
        evaluation = rows(2025)
        for row in evaluation:
            row.update(signal=75, outcome=int(row["security_id"] == 1))
        for month in range(1, 6):
            for day in range(2, 21):
                evaluation.append(dict(evaluation[0], security_id=1, observation_date=f"2025-{month:02d}-{day:02d}",
                                       label_date=f"2025-{month + 1:02d}-01", outcome=1))
        report = calibration.evaluate(model, evaluation)
        probability = model["bins"][1]["probability"]
        expected = ((1 - probability) ** 2 + 19 * probability ** 2) / 20
        self.assertAlmostEqual(expected, report["security_equal_brier"])
        self.assertNotAlmostEqual(report["brier"], report["security_equal_brier"])

    def test_unknown_and_future_strata_keep_the_full_denominator(self):
        model = calibration.fit(rows(), config())
        data = rows(2025)
        metadata = {"value": "COMPUTER", "source_date": "2024-01-01", "source_sha256": "a" * 64}
        for row in data:
            row["strata"] = {"industry": dict(metadata)}
        data[0]["strata"]["industry"]["source_date"] = "2026-01-01"
        data[1]["strata"] = {}
        report = calibration.evaluate(model, data)
        industry = [item for item in report["strata"] if item["dimension"] == "industry"]
        self.assertEqual(100, sum(item["total"] for item in industry))
        unknown = next(item for item in industry if item["value"] == "UNKNOWN")
        self.assertEqual(2, unknown["total"])
        self.assertEqual(1, unknown["source_reasons"]["SOURCE_AFTER_OBSERVATION"])
        self.assertEqual("INSUFFICIENT_SUPPORT", unknown["status"])
        self.assertFalse(unknown["formal_allowed"])


if __name__ == "__main__":
    unittest.main()
