"""Synthetic external receipts and cash-neutral accounting; not actual performance evidence."""

import copy
import sys
import unittest
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_cash_flows as cash_flows
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_portfolio_uncertainty as uncertainty
import research_source_audit as source_audit
import test_research_industry_benchmark as benchmark_fixture
import test_research_portfolio as portfolio_fixture
import test_research_portfolio_uncertainty as uncertainty_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_pretrade_risk as pretrade_fixture
import test_research_protocol as protocol_fixture
import test_research_source_audit as audit_fixture


def enable(evidence):
    evidence["execution"]["portfolio_ledger"]["cash_flow_policy"] = cash_flows.POLICY


def receipts(payload, rows):
    for source in payload["arms"].values():
        source["cash_flows"] = copy.deepcopy(rows)
        source["cash_flows_complete"] = True
        for order in source["orders"]:
            order["executed_at_utc"] = order["date"] + "T01:30:00Z"
    portfolio_fixture.reseal(payload)


def flow(date, amount=1000, kind="DEPOSIT", sequence=1, identity="FLOW-1"):
    return {"flow_id": identity, "date": date, "sequence": sequence, "kind": kind, "timing": "AFTER_SESSION_CLOSE",
            "currency": "CNY", "amount_cny": amount, "posted_at_utc": date + "T07:01:%02dZ" % sequence,
            "source_reference": "SYNTHETIC_EXTERNAL_RECEIPT_ONLY"}


class ResearchCashFlowsTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        self.spec, self.evidence = self.fixture.spec, self.fixture.documents
        self.spec["benchmark_definition"] = benchmark_fixture.benchmark.DEFINITION
        self.evidence["execution"].update(portfolio_ledger=portfolio_fixture.config(), portfolio_benchmark=benchmark_fixture.benchmark_config())
        enable(self.evidence)
        self.fixture.save_document("execution")
        self.payload = portfolio_fixture.fixture_payload(self.spec, self.evidence)
        benchmark_fixture.attach_source(self.payload, self.evidence)
        self.dates = sorted({row["date"] for row in self.payload["market"]["rows"]})
        receipts(self.payload, [])

    def generate(self):
        portfolio_fixture.reseal(self.payload)
        return portfolio.generate(self.spec, self.evidence, self.payload)

    def cash_only(self):
        for source in self.payload["arms"].values():
            source["orders"] = []
            source["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_CASH_ONLY")

    def test_pure_deposit_and_withdrawal_change_account_nav_but_not_return_or_drawdown(self):
        self.cash_only()
        receipts(self.payload, [flow(self.dates[1]), flow(self.dates[2], 500, "WITHDRAWAL", identity="FLOW-2")])
        report = self.generate()
        arm = report["arms"]["A_BASELINE"]
        self.assertEqual(10500, arm["daily"][-1]["nav_cny"])
        self.assertTrue(all(row["performance_nav_cny"] == 10000 for row in arm["daily"]))
        self.assertEqual(0, arm["risk"]["total_return_pct"])
        self.assertEqual(0, arm["risk"]["max_drawdown_pct"])
        self.assertEqual(500, arm["net_external_flow_cny"])
        self.assertEqual(2, len(arm["cash_flow_settlements"]))
        self.assertEqual(-4, arm["industry_comparison"]["net_minus_gross_basket_pp"])
        diagnostic = uncertainty.analyze(report, uncertainty_fixture.config())
        self.assertAlmostEqual(-4, diagnostic["arm_excess"]["A_BASELINE"]["point_net_minus_gross_basket_pp"])

    def test_deposit_with_real_trades_matches_independent_subperiod_hand_calculation(self):
        receipts(self.payload, [flow(self.dates[1], 5000)])
        arm = self.generate()["arms"]["A_BASELINE"]
        expected = Decimal("10194.50") * Decimal("15087.85") / Decimal("15194.50")
        self.assertEqual(15087.85, arm["daily"][-1]["nav_cny"])
        self.assertEqual(10194.5, arm["daily"][1]["nav_before_external_flow_cny"])
        self.assertEqual(15194.5, arm["daily"][1]["nav_cny"])
        self.assertAlmostEqual(float(expected), arm["daily"][-1]["performance_nav_cny"])
        self.assertAlmostEqual(float((expected / 10000 - 1) * 100), arm["risk"]["total_return_pct"])
        self.assertLess(arm["risk"]["total_return_pct"], 2)
        self.assertEqual("END_SESSION_FLOW_NEUTRAL_UNITIZED", arm["risk"]["return_basis"])

    def test_withdrawal_exposure_change_uses_post_flow_capital_not_original_capital(self):
        receipts(self.payload, [flow(self.dates[1], 5000, "WITHDRAWAL")])
        arm = self.generate()["arms"]["A_BASELINE"]
        expected = Decimal("10194.50") * Decimal("5087.85") / Decimal("5194.50")
        self.assertEqual(5087.85, arm["daily"][-1]["nav_cny"])
        self.assertAlmostEqual(float(expected), arm["daily"][-1]["performance_nav_cny"])
        self.assertAlmostEqual(float((expected / 10000 - 1) * 100), arm["risk"]["total_return_pct"])
        self.assertLess(arm["risk"]["max_drawdown_pct"], 5)

    def test_end_session_deposit_cannot_pay_for_an_earlier_buy(self):
        for source in self.payload["arms"].values():
            buy, sell = source["orders"]
            buy.update(quantity=1000, fees_cny={"commission": 10}, additional_slippage_cny=5)
            sell.update(quantity=1000, allocations=[{"buy_order_id": "BUY-1", "quantity": 1000}],
                        fees_cny={"commission": 11, "sell_tax": 11}, additional_slippage_cny=5.5)
        receipts(self.payload, [flow(self.dates[1], 5000)])
        with self.assertRaisesRegex(ValueError, "现金不足"):
            self.generate()

    def test_withdrawal_cannot_spend_unsold_assets_or_net_later_deposit(self):
        receipts(self.payload, [flow(self.dates[1], 9500, "WITHDRAWAL"), flow(self.dates[1], 10000, sequence=2, identity="FLOW-2")])
        with self.assertRaisesRegex(ValueError, "出金现金不足"):
            self.generate()
        receipts(self.payload, [flow(self.dates[1], 10000), flow(self.dates[1], 9500, "WITHDRAWAL", sequence=2, identity="FLOW-2")])
        self.assertEqual(10587.85, self.generate()["arms"]["A_BASELINE"]["daily"][-1]["nav_cny"])

    def test_full_cash_redemption_is_explicitly_unsupported(self):
        self.cash_only()
        receipts(self.payload, [flow(self.dates[1], 10000, "WITHDRAWAL")])
        with self.assertRaisesRegex(ValueError, "清算后重新开户"):
            self.generate()
        receipts(self.payload, [flow(self.dates[1], 10000, "WITHDRAWAL"), flow(self.dates[1], 10000, sequence=2, identity="FLOW-2")])
        with self.assertRaisesRegex(ValueError, "清算后重新开户"):
            self.generate()

    def test_unknown_intraday_currency_precision_and_duplicate_receipts_are_rejected(self):
        original = flow(self.dates[1])
        mutations = (("kind", "CASH_DIVIDEND"), ("timing", "INTRADAY"), ("currency", "USD"), ("amount_cny", .001),
                     ("amount_cny", True), ("amount_cny", float("nan")), ("sequence", True), ("source_reference", ""))
        for key, value in mutations:
            if key == "amount_cny" and type(value) is float and value != value:
                with self.assertRaises(ValueError):
                    cash_flows.prepare([dict(original, **{key: value})], self.dates, [])
                continue
            receipts(self.payload, [dict(original, **{key: value})])
            with self.assertRaises(ValueError):
                self.generate()
        receipts(self.payload, [original, dict(original, sequence=2)])
        with self.assertRaisesRegex(ValueError, "ID无效或重复"):
            self.generate()

    def test_receipt_dates_and_actual_order_clock_must_fit_close_policy(self):
        original = flow(self.dates[1])
        for changed in (dict(original, date=self.dates[0]), dict(original, date="2025-01-01"),
                        dict(original, posted_at_utc=self.dates[1] + "T07:00:00Z"),
                        dict(original, posted_at_utc=self.dates[1] + "T16:00:00Z")):
            receipts(self.payload, [changed])
            with self.assertRaises(ValueError):
                self.generate()
        for executed in (None, self.dates[1] + "T07:01:00Z", self.dates[0] + "T01:30:00Z"):
            receipts(self.payload, [original])
            self.payload["arms"]["A_BASELINE"]["orders"][0]["executed_at_utc"] = executed
            with self.assertRaises(ValueError):
                self.generate()

    def test_different_funding_cannot_be_mixed_even_when_every_receipt_is_valid(self):
        receipts(self.payload, [flow(self.dates[1])])
        self.payload["arms"]["C_KRONOS"]["cash_flows"][0]["amount_cny"] = 2000
        with self.assertRaisesRegex(ValueError, "相同日期/顺序/方向/金额"):
            self.generate()
        self.payload["arms"]["C_KRONOS"]["cash_flows"][0]["amount_cny"] = 1000.0
        self.assertFalse(self.generate()["eligible_for_adoption"])

    def test_none_policy_and_incomplete_collection_are_not_silently_upgraded(self):
        receipts(self.payload, [flow(self.dates[1])])
        self.evidence["execution"]["portfolio_ledger"]["cash_flow_policy"] = "NONE"
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertIn("EXTERNAL_CASH_FLOWS_UNSUPPORTED", arm["blocking_reasons"])
        self.assertIsNone(arm["risk"])
        enable(self.evidence)
        self.payload["arms"]["C_KRONOS"]["cash_flows_complete"] = False
        report = self.generate()
        self.assertIn("EXTERNAL_CASH_FLOW_SOURCE_INCOMPLETE", report["arms"]["C_KRONOS"]["blocking_reasons"])
        self.assertIsNone(report["comparisons"]["C_KRONOS"]["net_return_delta_pp"])

    def test_missing_mark_breaks_performance_chain_instead_of_restarting_after_deposit(self):
        for source in self.payload["arms"].values():
            source["orders"] = source["orders"][:1]
        receipts(self.payload, [flow(self.dates[3])])
        self.payload["market"]["rows"] = [row for row in self.payload["market"]["rows"] if row["date"] != self.dates[2]]
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual("VALUATION_INCOMPLETE", arm["status"])
        self.assertIsNotNone(arm["daily"][4]["nav_cny"])
        self.assertTrue(all(row["performance_nav_cny"] is None for row in arm["daily"][2:]))
        self.assertIsNone(arm["risk"]["total_return_pct"])

    def test_long_cash_only_account_has_zero_tail_risk_and_block_excess_after_funding_changes(self):
        first = next(row for row in self.evidence["observations"]["rows"] if row["partition"] == "final_holdout")
        calendar = self.evidence["calendar"]["sessions"]
        start = calendar.index(self.dates[0])
        dates = calendar[start:start + 101]
        second = dict(first, observation_date=dates[80], input_cutoff=dates[80], entry_date=dates[81],
                      bar_dates=dates[80:], label_dates={str(h): dates[80 + h] for h in (5, 10, 20)})
        self.evidence["observations"]["rows"].append(second)
        quote = self.payload["market"]["rows"][0]
        self.payload["market"].update(rows=[dict(quote, date=date) for date in dates], data_cutoff=dates[-1])
        index = self.payload["industry_benchmark"]["rows"][0]
        self.payload["industry_benchmark"].update(rows=[dict(index, date=date, level=100) for date in dates], data_cutoff=dates[-1])
        self.payload["industry_benchmark"]["rows_sha256"] = portfolio.digest(self.payload["industry_benchmark"]["rows"])
        self.payload["corporate_actions"]["coverage"]["end_date"] = dates[-1]
        self.cash_only()
        for source in self.payload["arms"].values():
            source["opportunities"].append({"security_id": 1, "observation_date": dates[80], "status": "NOT_SELECTED", "reason": "SYNTHETIC_CASH_ONLY"})
        receipts(self.payload, [flow(dates[30]), flow(dates[60], 500, "WITHDRAWAL", identity="FLOW-2")])
        report = self.generate()
        risk = report["arms"]["A_BASELINE"]["risk"]
        self.assertEqual(100, risk["daily_return_days"])
        self.assertEqual(5, risk["tail_observations"])
        self.assertEqual(0, risk["historical_var_loss_pct"])
        self.assertEqual(0, risk["historical_es_loss_pct"])
        self.assertEqual(0, risk["max_drawdown_pct"])
        diagnostic = uncertainty.analyze(report, uncertainty_fixture.config())
        self.assertEqual("CONDITIONAL_PATH_DIAGNOSTIC_ONLY", diagnostic["status"])
        self.assertEqual([0, 0], diagnostic["arm_excess"]["A_BASELINE"]["conditional_percentile_interval_pp"])
        self.assertFalse(diagnostic["eligible_for_adoption"])

    def test_unhandled_corporate_action_still_blocks_entire_window(self):
        self.payload["corporate_actions"]["events"] = [{"security_id": 1, "type": "CASH_DIVIDEND"}]
        report = self.generate()
        self.assertTrue(all("CORPORATE_ACTION_WINDOW_UNSUPPORTED" in row["blocking_reasons"] for row in report["arms"].values()))
        self.assertTrue(all(row["risk"] is None for row in report["arms"].values()))

    def test_pretrade_cash_replay_includes_prior_close_flow_but_not_same_day_future_flow(self):
        first = next(row for row in self.evidence["observations"]["rows"] if row["partition"] == "final_holdout")
        calendar = self.evidence["calendar"]["sessions"]
        start = calendar.index(self.dates[0])
        dates = calendar[start:start + 23]
        second = dict(first, observation_date=dates[2], input_cutoff=dates[2], entry_date=dates[3],
                      bar_dates=dates[2:], label_dates={str(h): dates[2 + h] for h in (5, 10, 20)})
        self.evidence["observations"]["rows"].append(second)
        for date in dates[-2:]:
            self.payload["market"]["rows"].append(dict(self.payload["market"]["rows"][-1], date=date))
            self.payload["industry_benchmark"]["rows"].append(dict(self.payload["industry_benchmark"]["rows"][-1], date=date))
        self.payload["market"]["data_cutoff"] = dates[-1]
        self.payload["industry_benchmark"]["data_cutoff"] = dates[-1]
        self.payload["industry_benchmark"]["rows_sha256"] = portfolio.digest(self.payload["industry_benchmark"]["rows"])
        self.payload["corporate_actions"]["coverage"]["end_date"] = dates[-1]
        for source in self.payload["arms"].values():
            buy, sell = source["orders"]
            source["orders"].extend([dict(copy.deepcopy(buy), order_id="BUY-2", date=dates[3], observation_date=dates[2]),
                                     dict(copy.deepcopy(sell), order_id="SELL-2", date=dates[4], observation_date=dates[2],
                                          allocations=[{"buy_order_id": "BUY-2", "quantity": 100}])])
            source["opportunities"].append({"security_id": 1, "observation_date": dates[2], "status": "FILLED"})
        receipts(self.payload, [flow(dates[1], 5000)])
        self.evidence["execution"]["portfolio_pretrade"] = pretrade_fixture.policy()
        pretrade_fixture.snapshots(self.payload, self.evidence)
        review = self.generate()["arms"]["A_BASELINE"]["pretrade_review"]
        self.assertEqual(10000, review["orders"][0]["cash_before_cny"])
        self.assertEqual(15087.85, review["orders"][1]["cash_before_cny"])
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", review["status"])

    def test_source_publication_cannot_precede_included_cash_receipt(self):
        receipts(self.payload, [flow(self.dates[-1])])
        self.evidence["execution"]["portfolio_source_audit"] = audit_fixture.policy()
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        review = source_audit.audit(self.spec, self.evidence, self.payload, self.dates)
        self.assertEqual(3, review["checked_normalized_bindings"])
        for arm in portfolio.ARMS:
            self.assertIn("DECLARED_TIME_INVALID", {row["code"] for row in review["components"]["arms." + arm]["issues"]})
            entry = self.payload["source_provenance"]["components"]["arms." + arm]
            entry.update(declared_published_at=self.dates[-1] + "T07:02:00Z", declared_received_at=self.dates[-1] + "T07:03:00Z")
        self.assertEqual(7, source_audit.audit(self.spec, self.evidence, self.payload, self.dates)["checked_normalized_bindings"])


class RegisteredCashFlowsTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        windows_fixture.configure(self.fixture)
        enable(self.fixture.documents)
        self.fixture.save_document("execution")

    def inputs(self, spec, evidence):
        inputs = windows_fixture.payload(spec, evidence)
        for source in inputs["scope_inputs"].values():
            date = source["market"]["rows"][1]["date"]
            receipts(source, [flow(date)])
        return inputs

    def test_pipeline_seals_full_windows_without_treating_funding_as_profit(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        inputs = self.inputs(spec, evidence)
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        self.assertEqual(5, len(report["scopes"]))
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        for scope in report["scopes"].values():
            arm = scope["report"]["arms"]["A_BASELINE"]
            self.assertEqual(1000, arm["net_external_flow_cny"])
            self.assertLess(arm["risk"]["total_return_pct"], 2)
        self.assertIn("research_cash_flows.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_change_flow_accounting_policy_after_viewing(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_ledger"]["cash_flow_policy"] = "NONE"
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        changed_spec, changed_evidence = pipeline.context(changed)
        inputs = self.inputs(changed_spec, changed_evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
