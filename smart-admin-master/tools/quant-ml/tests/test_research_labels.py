import copy
import sys
import unittest
from datetime import date, timedelta
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_labels as labels


def fixture(event="DIRECTION_POSITIVE"):
    dates = []
    current = date(2024, 1, 1)
    while len(dates) < 21:
        if current.weekday() < 5:
            dates.append(current.isoformat())
        current += timedelta(days=1)
    observation = {"security_id": 1, "observation_date": dates[0], "partition": "development",
                   "entry_date": dates[1], "bar_dates": dates,
                   "label_dates": {str(h): dates[h] for h in (5, 10, 20)}}
    bars = [{"date": value, "open": 10, "high": 10.5, "low": 9.5, "close": 10.1,
             "volume": 100, "amount": 1000} for value in dates]
    market = {"security_id": 1, "source_reference": "TEST_FIXTURE", "adjust_type": "forward",
              "point_in_time_adjustment_audited": True, "completed_daily_bars": True, "data_cutoff": dates[-1],
              "bars": bars, "bars_sha256": labels.digest(bars)}
    receipt = {"security_id": 1, "observation_date": dates[0], "rules_sha256": "a" * 64,
               "basis": "AUDITED_SIMULATION_RECEIPT", "status": "FILLED", "entry_allowed": True,
               "slippage_treatment": "ADDITIONAL_ASSUMED_SLIPPAGE",
               "entry_date": dates[1], "entry_price": 10, "exit_date": dates[-1], "exit_price": 10.1,
               "exit_allowed": True, "exit_reason": "TIME_LIMIT"}
    execution = {"source_reference": "TEST_RECEIPT", "receipt": receipt, "receipt_sha256": labels.digest(receipt)}
    config = {"execution_policy": "RECEIPT_REQUIRED", "event": event, "horizon": 20, "minimum_exit_bar": 2,
              "target_pct": 20, "stop_pct": 20, "round_trip_cost_pct": 0.3, "slippage_pct": 0.1,
              "slippage_treatment": "ADDITIONAL_ASSUMED_SLIPPAGE",
              "direction_basis": "NET_FORWARD_RETURN", "excess_basis": "NET_STOCK_MINUS_GROSS_BENCHMARK"}
    return observation, market, execution, config


class ResearchLabelsTest(unittest.TestCase):
    def test_forward_label_is_separate_from_receipt_payoff_and_costs_are_explicit(self):
        observation, market, execution, config = fixture()
        result = labels.build(observation, market, execution, config, "a" * 64)
        self.assertAlmostEqual(1, result["forward_gross_return_pct"])
        self.assertAlmostEqual(0.6, result["actual_trade_net_return_pct"])
        self.assertEqual("UNRESOLVED", result["payoff_scenario"])
        self.assertEqual(1, result["outcome"])
        self.assertFalse(result["formal_allowed"])
        execution["receipt"].pop("exit_date")
        execution["receipt"]["exit_price"] = None
        execution["receipt_sha256"] = labels.digest(execution["receipt"])
        result = labels.build(observation, market, execution, config, "a" * 64)
        self.assertIsNotNone(result["forward_gross_return_pct"])
        self.assertIsNone(result["actual_trade_gross_return_pct"])

    def test_same_bar_target_and_stop_is_ambiguous_not_assumed_winner(self):
        observation, market, execution, config = fixture("TARGET_BEFORE_STOP")
        market["bars"][2].update(high=13, low=7)
        market["bars_sha256"] = labels.digest(market["bars"])
        result = labels.build(observation, market, execution, config, "a" * 64)
        self.assertEqual("AMBIGUOUS_INTRABAR", result["status"])
        self.assertIsNone(result["outcome"])

    def test_gap_open_determines_first_boundary_but_not_fictitious_stop_fill(self):
        observation, market, execution, config = fixture("TARGET_BEFORE_STOP")
        market["bars"][2].update(open=7, high=13, low=6, close=10)
        market["bars_sha256"] = labels.digest(market["bars"])
        result = labels.build(observation, market, execution, config, "a" * 64)
        self.assertEqual("STOP_FIRST", result["status"])
        self.assertEqual(0, result["outcome"])
        self.assertAlmostEqual(1, result["actual_trade_gross_return_pct"])  # From the receipt, not stop=8.

    def test_entry_day_boundary_cannot_create_t_plus_zero_exit(self):
        observation, market, execution, config = fixture("TARGET_BEFORE_STOP")
        market["bars"][1].update(high=13, low=7)
        market["bars_sha256"] = labels.digest(market["bars"])
        self.assertEqual("NOT_TRIGGERED", labels.build(observation, market, execution, config, "a" * 64)["status"])
        execution["receipt"].update(exit_date=observation["entry_date"])
        execution["receipt_sha256"] = labels.digest(execution["receipt"])
        with self.assertRaisesRegex(ValueError, "同日退出"):
            labels.build(observation, market, execution, config, "a" * 64)

    def test_unfilled_is_cash_and_not_a_negative_direction_label(self):
        observation, market, execution, config = fixture()
        execution["receipt"].update(status="UNFILLED", entry_price=None, exit_price=None, unfilled_reason="LIMIT_LOCKED")
        execution["receipt_sha256"] = labels.digest(execution["receipt"])
        result = labels.build(observation, market, execution, config, "a" * 64)
        self.assertEqual("UNFILLED", result["status"])
        self.assertEqual(0, result["actual_trade_net_return_pct"])
        self.assertIsNone(result["outcome"])

    def test_unknown_execution_and_missing_benchmark_are_preserved(self):
        observation, market, execution, config = fixture("INDUSTRY_EXCESS_POSITIVE")
        self.assertEqual("EXECUTION_SOURCE_MISSING", labels.build(observation, market, None, config, "a" * 64)["status"])
        result = labels.build(observation, market, execution, config, "a" * 64)
        self.assertEqual("BENCHMARK_SOURCE_MISSING", result["status"])
        self.assertIsNone(result["outcome"])

    def test_identity_hash_date_and_unexecutable_price_are_rejected(self):
        for kind in ("identity", "hash", "date", "price", "rules", "zero_volume", "incomplete_bar"):
            observation, market, execution, config = fixture()
            if kind == "identity":
                execution["receipt"]["security_id"] = 2
            elif kind == "hash":
                market["bars"][2]["close"] = 10.2
            elif kind == "date":
                market["bars"][2]["date"] = observation["bar_dates"][1]
                market["bars_sha256"] = labels.digest(market["bars"])
            elif kind == "price":
                execution["receipt"]["entry_price"] = 20
            elif kind == "zero_volume":
                market["bars"][1]["volume"] = 0
                market["bars_sha256"] = labels.digest(market["bars"])
            elif kind == "incomplete_bar":
                market["completed_daily_bars"] = False
            else:
                execution["receipt"]["rules_sha256"] = "b" * 64
            execution["receipt_sha256"] = labels.digest(execution["receipt"])
            with self.subTest(kind=kind), self.assertRaises(ValueError):
                labels.build(observation, market, execution, config, "a" * 64)

    def test_industry_excess_uses_same_entry_exit_dates_and_known_membership(self):
        observation, market, execution, config = fixture("INDUSTRY_EXCESS_POSITIVE")
        values = {observation["entry_date"]: 100, observation["label_dates"]["20"]: 102}
        benchmark = {"source_reference": "TEST_BENCHMARK", "membership_known_date": observation["observation_date"],
                     "levels": values, "levels_sha256": labels.digest(values)}
        result = labels.build(observation, market, execution, config, "a" * 64, benchmark)
        self.assertAlmostEqual(-1.4, result["industry_excess_return_pct"])
        self.assertEqual(0, result["outcome"])
        benchmark["membership_known_date"] = observation["bar_dates"][2]
        with self.assertRaisesRegex(ValueError, "归属晚于"):
            labels.build(observation, market, execution, config, "a" * 64, benchmark)

    def test_actual_execution_prices_are_not_charged_assumed_slippage_twice(self):
        observation, market, execution, config = fixture()
        config["slippage_treatment"] = "ALREADY_IN_RECEIPT_PRICES"
        execution["receipt"].update(basis="ACTUAL_RECEIPT", slippage_treatment="ALREADY_IN_RECEIPT_PRICES")
        execution["receipt_sha256"] = labels.digest(execution["receipt"])
        result = labels.build(observation, market, execution, config, "a" * 64)
        self.assertAlmostEqual(0.7, result["actual_trade_net_return_pct"])


if __name__ == "__main__":
    unittest.main()
