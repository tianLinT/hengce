import copy
import math
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_scenarios as scenarios


def config():
    return {"scenario_definition": "RECEIPT_PAYOFF_V1", "horizon": 20,
            "prior": {"source": "DEVELOPMENT_ONLY", "label_end": "2023-12-01",
                      "concentrations": {key: 1 for key in scenarios.SCENARIOS}},
            "bin_edges": [0, 100], "min_events": 20, "min_securities": 10, "min_months": 5}


def rows(year=2024, partition="calibration"):
    return [{"security_id": security, "observation_date": f"{year}-{month:02d}-01",
             "label_date": f"{year}-{month + 1:02d}-01", "partition": partition, "horizon": 20, "signal": 50,
             "scenario": scenarios.SCENARIOS[(security + month) % 4]}
            for month in range(1, 6) for security in range(1, 21)]


def features(data):
    return [{key: row[key] for key in ("security_id", "observation_date", "horizon", "signal")} for row in data]


class ResearchScenariosTest(unittest.TestCase):
    def test_four_probabilities_are_complete_normalized_and_research_only(self):
        model = scenarios.fit(rows(), config())
        self.assertEqual(model, scenarios.fit(list(reversed(rows())), config()))
        result = scenarios.predict(model, features(rows(2025)))[0]
        self.assertEqual(set(scenarios.SCENARIOS), set(result["probabilities"]))
        self.assertAlmostEqual(1, sum(result["probabilities"].values()))
        self.assertFalse(result["formal_allowed"])

    def test_rare_unobserved_outcome_is_not_falsely_assigned_zero_probability(self):
        data = rows()
        for row in data:
            row["scenario"] = "WIN"
        model = scenarios.fit(data, config())
        probabilities = model["bins"][0]["probabilities"]
        self.assertLess(probabilities["WIN"], 1)
        self.assertGreater(probabilities["LOSS"], 0)
        self.assertEqual(0, model["bins"][0]["scenario_counts"]["UNFILLED"])

    def test_repeated_stock_does_not_gain_extra_total_weight(self):
        data = rows()
        expected = scenarios.fit(data, config())["bins"][0]["probabilities"]
        duplicate_history = [dict(row, observation_date=row["observation_date"][:-2] + "02")
                             for row in data if row["security_id"] == 1]
        actual = scenarios.fit(data + duplicate_history, config())["bins"][0]["probabilities"]
        for key in scenarios.SCENARIOS:
            self.assertAlmostEqual(expected[key], actual[key])

    def test_sparse_bins_and_out_of_range_signal_are_not_replaced_with_fake_valid_estimates(self):
        model = scenarios.fit(rows()[:8], config())
        result = scenarios.predict(model, features(rows(2025)))
        self.assertTrue(all(row["probabilities"] is None for row in result))
        data = features(rows(2025))
        data[0]["signal"] = 101
        self.assertEqual("OUTSIDE_FROZEN_BINS", scenarios.predict(model, data)[0]["status"])

    def test_prior_leakage_duplicate_unknown_and_nonfinite_results_are_rejected(self):
        prior = config()
        prior["prior"]["label_end"] = "2024-01-01"
        with self.assertRaises(ValueError):
            scenarios.fit(rows(), prior)
        for key, value in (("scenario", None), ("signal", float("nan")), ("horizon", 5)):
            data = rows()
            data[0][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                scenarios.fit(data, config())
        with self.assertRaises(ValueError):
            scenarios.fit(rows() + [rows()[0]], config())

    def test_evaluation_is_read_only_and_future_results_are_forbidden_in_prediction_features(self):
        model = scenarios.fit(rows(), config())
        original = copy.deepcopy(model)
        data = rows(2025, "final_holdout")
        report = scenarios.evaluate(model, data)
        self.assertEqual("DESCRIPTIVE_ONLY", report["status"])
        self.assertTrue(math.isfinite(report["multiclass_brier"]))
        self.assertEqual(4, len(report["reliability"]))
        for row in data:
            row["scenario"] = "LOSS"
        scenarios.evaluate(model, data)
        self.assertEqual(original, model)
        with self.assertRaisesRegex(ValueError, "未来结果"):
            scenarios.predict(model, data)

    def test_modified_model_and_prediction_overlapping_calibration_labels_fail(self):
        model = scenarios.fit(rows(), config())
        with self.assertRaisesRegex(ValueError, "标签重叠"):
            scenarios.predict(model, features(rows()))
        model["bins"][0]["probabilities"]["WIN"] = 0.99
        with self.assertRaisesRegex(ValueError, "指纹"):
            scenarios.predict(model, features(rows(2025)))


if __name__ == "__main__":
    unittest.main()
