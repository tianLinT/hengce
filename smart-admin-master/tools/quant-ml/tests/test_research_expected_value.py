import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_expected_value as ev


def fixture():
    config = {"development_label_end": "2024-04-01", "horizon": 20, "outcome_definition": "TEST_ONLY",
              "return_basis": "GROSS_PCT_FROM_EXECUTABLE_ENTRY", "min_events": 20, "min_securities": 10}
    rows = [{"security_id": security, "observation_date": f"2024-01-{day:02d}", "label_date": "2024-03-01",
             "horizon": 20, "partition": "development", "scenario": scenario, "gross_return_pct": value}
            for scenario, value, day_offset in (("WIN", 2, 0), ("LOSS", -10, 2), ("UNRESOLVED", 1, 4))
            for day in (1 + day_offset, 2 + day_offset) for security in range(1, 11)]
    return rows, config


class ResearchExpectedValueTest(unittest.TestCase):
    def test_high_win_rate_can_still_have_negative_expected_return(self):
        rows, config = fixture()
        model = ev.fit_payoffs(rows, config)
        result = ev.expected_value(model, {"WIN": 0.8, "LOSS": 0.2, "UNRESOLVED": 0, "UNFILLED": 0},
                                   "2025-01-01", 0.3, 0.1)
        self.assertAlmostEqual(-0.8, result["expected_net_pct"])
        self.assertFalse(result["buy_allowed"])

    def test_unresolved_result_and_unfilled_cash_are_explicit_and_cost_only_on_fills(self):
        rows, config = fixture()
        result = ev.expected_value(ev.fit_payoffs(rows, config),
                                   {"WIN": 0.2, "LOSS": 0.1, "UNRESOLVED": 0.2, "UNFILLED": 0.5},
                                   "2025-01-01", 0.3, 0.1)
        self.assertAlmostEqual(-0.4, result["expected_gross_pct"])
        self.assertAlmostEqual(0.2, result["expected_cost_pct"])
        self.assertAlmostEqual(-0.6, result["expected_net_pct"])

    def test_missing_payoff_is_not_replaced_by_zero(self):
        rows, config = fixture()
        model = ev.fit_payoffs([row for row in rows if row["scenario"] != "LOSS"], config)
        result = ev.expected_value(model, {"WIN": 0.9, "LOSS": 0.1, "UNRESOLVED": 0, "UNFILLED": 0},
                                   "2025-01-01", 0.3, 0)
        self.assertIsNone(result["expected_net_pct"])
        self.assertEqual(["LOSS"], result["missing_scenarios"])

    def test_holdout_payoffs_future_labels_duplicates_and_missing_probability_are_rejected(self):
        original, config = fixture()
        for key, value in (("partition", "final_holdout"), ("label_date", "2025-01-01")):
            rows = copy.deepcopy(original)
            rows[0][key] = value
            with self.assertRaises(ValueError):
                ev.fit_payoffs(rows, config)
        with self.assertRaises(ValueError):
            ev.fit_payoffs(original + [original[0]], config)
        with self.assertRaises(ValueError):
            ev.expected_value(ev.fit_payoffs(original, config), {"WIN": 0.8, "LOSS": 0.2}, "2025-01-01", 0, 0)

    def test_repeated_correlated_signals_do_not_become_extra_independent_evidence(self):
        signal = {"security_id": 1, "evidence_id": "price-input-1", "information_group": "PRICE_TREND",
                  "source_sha256": "a" * 64, "source_date": "2024-01-01", "observation_date": "2024-01-02", "direction": 1}
        second = dict(signal, evidence_id="momentum-1", direction=-1)
        result = ev.group_evidence([signal, signal, second])
        self.assertEqual(1, len(result))
        self.assertEqual(2, result[0]["evidence_count"])
        self.assertTrue(result[0]["conflicting_directions"])
        self.assertIsNone(result[0]["independent_evidence_count"])
        with self.assertRaises(ValueError):
            ev.group_evidence([signal, dict(signal, observation_date="2024-01-03")])

    def test_receipt_price_slippage_is_not_deducted_again_in_expected_value(self):
        rows, config = fixture()
        config["slippage_treatment"] = "ALREADY_IN_RECEIPT_PRICES"
        result = ev.expected_value(ev.fit_payoffs(rows, config),
                                   {"WIN": 0.8, "LOSS": 0.2, "UNRESOLVED": 0, "UNFILLED": 0},
                                   "2025-01-01", 0.3, 0.1)
        self.assertAlmostEqual(0.3, result["expected_cost_pct"])


if __name__ == "__main__":
    unittest.main()
