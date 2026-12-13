import copy
import sys
import unittest
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_portfolio as portfolio
import research_pipeline as pipeline
import test_research_protocol as protocol_fixture


def config():
    return {"currency": "CNY", "price_basis": "RAW_UNADJUSTED", "initial_cash_cny": 10000,
            "initial_positions": "EMPTY", "cash_flow_policy": "NONE", "corporate_action_policy": "REJECT_ACTION_WINDOWS",
            "execution_policy": "EXPLICIT_COMPLETED_ORDER_RECEIPTS", "quantity_policy": "INTEGER_SHARES",
            "settlement_policy": "SALE_CASH_AVAILABLE_IN_RECORDED_ORDER", "valuation_policy": "RAW_CLOSE_CENT_PER_SECURITY",
            "turnover_policy": "GROSS_BUY_PLUS_SELL_OVER_PRIOR_NAV", "limit_check_basis": "CLOSE_MARK_ONLY_DESCRIPTIVE",
            "tail_policy": "WORST_CEIL_ALPHA_DAILY_RETURNS", "slippage_treatment": "ADDITIONAL_ASSUMED_SLIPPAGE",
            "additional_buy_slippage_pct": .05, "additional_sell_slippage_pct": .05,
            "fee_components": [{"name": "commission", "side": "BOTH", "rate_pct": .1, "minimum_cny": 5},
                               {"name": "sell_tax", "side": "SELL", "rate_pct": .1, "minimum_cny": 0}],
            "max_position_weight_pct": 25, "max_gross_weight_pct": 70, "max_positions": 10,
            "min_risk_return_days": 20, "min_tail_observations": 5, "tail_alpha": .05}


def fixture_payload(spec, evidence):
    observation = next(row for row in evidence["observations"]["rows"] if row["partition"] == "final_holdout")
    dates = observation["bar_dates"]
    quote_rows = [{"security_id": 1, "date": value, "open": 10, "high": 13, "low": 9,
                   "close": 12 if index == 1 else 10, "volume": 1000, "amount": 10000} for index, value in enumerate(dates)]
    market = {"source_reference": "SYNTHETIC_RAW_QUOTES", "price_basis": "RAW_UNADJUSTED", "currency": "CNY",
              "volume_unit": "SHARES", "amount_unit": "CNY", "completed_daily_bars": True, "data_cutoff": dates[-1],
              "rows": quote_rows, "rows_sha256": portfolio.digest(quote_rows)}
    coverage = {"security_ids": [1], "start_date": dates[0], "end_date": dates[-1], "complete": True}
    corporate = {"source_reference": "SYNTHETIC_ACTION_AUDIT", "coverage": coverage, "coverage_sha256": portfolio.digest(coverage),
                 "events": [], "events_sha256": portfolio.digest([])}
    arms = {}
    for arm in portfolio.ARMS:
        orders = [{"order_id": "BUY-1", "sequence": 1, "security_id": 1, "observation_date": dates[0], "date": dates[1],
                   "side": "BUY", "quantity": 100, "price": 10, "execution_allowed": True, "complete_order": True,
                   "fees_cny": {"commission": 5}, "additional_slippage_cny": .5},
                  {"order_id": "SELL-1", "sequence": 2, "security_id": 1, "observation_date": dates[0], "date": dates[2],
                   "side": "SELL", "quantity": 100, "price": 11, "execution_allowed": True, "complete_order": True,
                   "allocations": [{"buy_order_id": "BUY-1", "quantity": 100}],
                   "fees_cny": {"commission": 5, "sell_tax": 1.1}, "additional_slippage_cny": .55}]
        opportunities = [{"security_id": 1, "observation_date": dates[0], "status": "FILLED"}]
        arms[arm] = {"schema_version": "hengce.quant.portfolio-source.v1", "source_reference": "SYNTHETIC_ORDER_RECEIPTS",
                     "arm_id": arm, "protocol_sha256": portfolio.digest(spec),
                     "parameters_sha256": portfolio.digest(evidence["variants"]["arms"][arm]["parameters"]),
                     "execution_rules_sha256": spec["evidence"]["execution"]["sha256"], "execution_complete": True,
                     "basis": "AUDITED_SIMULATION_RECEIPT", "slippage_treatment": "ADDITIONAL_ASSUMED_SLIPPAGE",
                     "orders": orders, "orders_sha256": portfolio.digest(orders), "opportunities": opportunities,
                     "opportunities_sha256": portfolio.digest(opportunities), "cash_flows": [], "cash_flows_sha256": portfolio.digest([])}
    return {"partition": "final_holdout", "attempt_number": 1, "market": market, "corporate_actions": corporate, "arms": arms}


def reseal(payload):
    for source in payload["arms"].values():
        for key in ("orders", "opportunities", "cash_flows"):
            source[key + "_sha256"] = portfolio.digest(source[key])
    payload["market"]["rows_sha256"] = portfolio.digest(payload["market"]["rows"])
    for key in ("coverage", "events"):
        payload["corporate_actions"][key + "_sha256"] = portfolio.digest(payload["corporate_actions"][key])


class ResearchPortfolioTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        self.fixture.documents["execution"]["portfolio_ledger"] = config()
        self.fixture.save_document("execution")
        self.spec, self.evidence = self.fixture.spec, self.fixture.documents
        self.payload = fixture_payload(self.spec, self.evidence)

    def generate(self):
        reseal(self.payload)
        return portfolio.generate(self.spec, self.evidence, self.payload)

    def test_cash_shares_minimum_fees_and_daily_drawdown_match_hand_calculation(self):
        result = self.generate()
        arm = result["arms"]["A_BASELINE"]
        self.assertEqual("COMPLETE_DESCRIPTIVE_ONLY", arm["status"])
        self.assertEqual(8994.5, arm["daily"][1]["cash_cny"])
        self.assertEqual(10194.5, arm["daily"][1]["nav_cny"])
        self.assertEqual(10087.85, arm["daily"][-1]["nav_cny"])
        self.assertEqual([], arm["ending_lots"])
        self.assertAlmostEqual(.8785, arm["risk"]["total_return_pct"])
        self.assertAlmostEqual((10194.5 - 10087.85) / 10194.5 * 100, arm["risk"]["max_drawdown_pct"])
        self.assertEqual(11.1, arm["fees_cny"])
        self.assertEqual(1.05, arm["additional_slippage_cny"])
        self.assertEqual(21, arm["total_gross_turnover_over_initial_cash_pct"])
        self.assertIsNone(arm["risk"]["historical_es_loss_pct"])
        self.assertFalse(result["eligible_for_adoption"])

    def test_unknown_and_unfilled_opportunities_are_not_silently_removed(self):
        source = self.payload["arms"]["B_CALIBRATION_EV"]
        source["orders"] = []
        source["opportunities"][0].update(status="UNFILLED", reason="SYNTHETIC_LIMIT_BLOCKED")
        result = self.generate()
        cash = result["arms"]["B_CALIBRATION_EV"]
        self.assertEqual(1, cash["opportunities"]["UNFILLED"])
        self.assertEqual(0, cash["filled_opportunity_coverage"])
        self.assertEqual(0, cash["risk"]["total_return_pct"])
        self.assertAlmostEqual(-.8785, result["comparisons"]["B_CALIBRATION_EV"]["net_return_delta_pp"])
        source["opportunities"][0].update(status="UNKNOWN", reason="SOURCE_MISSING")
        unknown = self.generate()["arms"]["B_CALIBRATION_EV"]
        self.assertEqual("INCOMPLETE", unknown["status"])
        self.assertIsNone(unknown["risk"])
        self.assertEqual(1, unknown["opportunities"]["UNKNOWN"])

    def test_same_trade_percentage_different_cash_allocation_produces_different_portfolio_return(self):
        source = self.payload["arms"]["B_CALIBRATION_EV"]
        source["orders"][0].update(quantity=200, additional_slippage_cny=1)
        source["orders"][1].update(quantity=200, additional_slippage_cny=1.1, fees_cny={"commission": 5, "sell_tax": 2.2})
        source["orders"][1]["allocations"][0]["quantity"] = 200
        result = self.generate()
        self.assertAlmostEqual(1.857, result["arms"]["B_CALIBRATION_EV"]["risk"]["total_return_pct"])
        self.assertAlmostEqual(.9785, result["comparisons"]["B_CALIBRATION_EV"]["net_return_delta_pp"])
        self.assertEqual(21, result["comparisons"]["B_CALIBRATION_EV"]["gross_turnover_delta_pp"])
        self.assertIsNone(result["comparisons"]["B_CALIBRATION_EV"]["tail_loss_worsening_pp"])

    def test_missing_held_close_retains_shares_and_cash_but_blocks_all_risk_statistics(self):
        for source in self.payload["arms"].values():
            source["orders"][1]["date"] = self.payload["market"]["rows"][3]["date"]
        del self.payload["market"]["rows"][2]
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual("VALUATION_INCOMPLETE", arm["status"])
        self.assertIsNone(arm["risk"]["max_drawdown_pct"])
        self.assertIsNone(arm["daily"][2]["nav_cny"])
        self.assertEqual(100, arm["daily"][2]["positions"][0]["quantity"])
        self.assertIsNone(arm["daily"][2]["positions"][0]["market_value_cny"])
        self.assertEqual(8994.5, arm["daily"][2]["cash_cny"])

    def test_no_same_day_sale_no_oversell_and_no_future_cash_financing(self):
        original = copy.deepcopy(self.payload)
        for source in self.payload["arms"].values():
            source["orders"][1]["date"] = source["orders"][0]["date"]
        with self.assertRaisesRegex(ValueError, "同日卖出"):
            self.generate()
        self.payload = copy.deepcopy(original)
        for source in self.payload["arms"].values():
            sell = source["orders"][1]
            sell.update(quantity=101, fees_cny={"commission": 5, "sell_tax": 1.11}, additional_slippage_cny=.56)
            sell["allocations"][0]["quantity"] = 101
        with self.assertRaisesRegex(ValueError, "超卖"):
            self.generate()
        self.payload = copy.deepcopy(original)
        for source in self.payload["arms"].values():
            source["orders"][0].update(quantity=1100, fees_cny={"commission": 11}, additional_slippage_cny=5.5)
        self.payload["market"]["rows"][1]["volume"] = 10000
        with self.assertRaisesRegex(ValueError, "现金不足"):
            self.generate()

    def test_existing_positions_are_marked_without_fictitious_terminal_liquidation(self):
        for source in self.payload["arms"].values():
            source["orders"].pop()
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual(8994.5, arm["daily"][-1]["cash_cny"])
        self.assertEqual(9994.5, arm["daily"][-1]["nav_cny"])
        self.assertEqual(100, arm["ending_lots"][0]["remaining"])
        self.assertEqual(5, arm["fees_cny"])

    def test_actual_receipts_do_not_double_charge_assumed_slippage(self):
        config = self.evidence["execution"]["portfolio_ledger"]
        config.update(slippage_treatment="ALREADY_IN_RECEIPT_PRICES", additional_buy_slippage_pct=0, additional_sell_slippage_pct=0)
        for source in self.payload["arms"].values():
            source.update(basis="ACTUAL_RECEIPT", slippage_treatment="ALREADY_IN_RECEIPT_PRICES")
            for order in source["orders"]:
                order["additional_slippage_cny"] = 0
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual(10088.9, arm["daily"][-1]["nav_cny"])
        self.assertEqual(0, arm["additional_slippage_cny"])
        config["additional_buy_slippage_pct"] = .05
        with self.assertRaisesRegex(ValueError, "重复扣减"):
            self.generate()

    def test_source_identity_costs_missing_opportunities_and_adjusted_prices_are_rejected(self):
        original = copy.deepcopy(self.payload)
        for mutation in (lambda data: data["arms"]["A_BASELINE"].update(parameters_sha256="0" * 64),
                         lambda data: data["market"].update(price_basis="FORWARD_ADJUSTED"),
                         lambda data: data["arms"]["A_BASELINE"]["orders"][0]["fees_cny"].update(commission=1),
                         lambda data: data["arms"]["A_BASELINE"]["opportunities"].clear()):
            self.payload = copy.deepcopy(original)
            mutation(self.payload)
            with self.assertRaises(ValueError):
                self.generate()

    def test_corporate_action_window_or_unknown_execution_blocks_entire_arm_not_stock_filtering(self):
        self.payload["corporate_actions"]["events"] = [{"security_id": 1, "type": "SYNTHETIC_SPLIT"}]
        result = self.generate()
        self.assertTrue(all(row["risk"] is None for row in result["arms"].values()))
        self.assertTrue(all("CORPORATE_ACTION_WINDOW_UNSUPPORTED" in row["blocking_reasons"] for row in result["arms"].values()))
        self.payload["corporate_actions"]["events"] = []
        self.payload["arms"]["C_KRONOS"]["execution_complete"] = False
        result = self.generate()
        self.assertEqual("INCOMPLETE", result["comparisons"]["C_KRONOS"]["status"])
        self.assertIsNone(result["comparisons"]["C_KRONOS"]["net_return_delta_pp"])

    def test_close_limit_breaches_are_reported_without_deleting_receipts(self):
        self.evidence["execution"]["portfolio_ledger"]["max_position_weight_pct"] = 1
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertTrue(arm["limit_breaches"])
        self.assertEqual(2, len(arm["transactions"]))
        self.assertEqual(10087.85, arm["daily"][-1]["nav_cny"])

    def test_tail_risk_requires_enough_tail_days_and_uses_actual_cash_nav_not_event_returns(self):
        value = Decimal(10000)
        daily = [{"nav_cny": float(value)}]
        for index in range(100):
            if index < 5:
                value *= Decimal("0.9")
            daily.append({"nav_cny": float(value)})
        risk = portfolio.risk(daily, Decimal(10000), config())
        self.assertEqual(100, risk["daily_return_days"])
        self.assertEqual(5, risk["tail_observations"])
        self.assertAlmostEqual(10, risk["historical_var_loss_pct"])
        self.assertAlmostEqual(10, risk["historical_es_loss_pct"])
        self.assertAlmostEqual(40.951, risk["max_drawdown_pct"])

    def test_registered_pipeline_seals_four_groups_and_failure_keeps_attempt_reserved(self):
        bundle = self.fixture.register()
        frozen_spec, frozen_evidence = pipeline.context(bundle)
        payload = fixture_payload(frozen_spec, frozen_evidence)
        output = self.fixture.root / "runs"
        first = pipeline.run(bundle, "build-portfolio-comparison", payload, output)
        self.assertEqual(first, pipeline.run(bundle, "build-portfolio-comparison", payload, output))
        result = pipeline.verify_record(first)["result"]
        self.assertFalse(result["eligible_for_adoption"])
        self.assertEqual(set(portfolio.ARMS), set(result["arms"]))
        bad = copy.deepcopy(payload)
        bad["attempt_number"] = 2
        bad["arms"]["A_BASELINE"]["parameters_sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "冻结参数"):
            pipeline.run(bundle, "build-portfolio-comparison", bad, output)
        fixed = copy.deepcopy(payload)
        fixed["attempt_number"] = 2
        with self.assertRaises(ValueError):
            pipeline.run(bundle, "build-portfolio-comparison", fixed, output)


if __name__ == "__main__":
    unittest.main()
