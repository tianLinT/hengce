"""Synthetic assessment and debit clocks; no inferred tax rates or retrospective net performance."""

import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_deferred_dividend_tax as deferred_tax
import research_dividends as dividends
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_source_audit as source_audit
import test_research_cash_flows as flow_fixture
import test_research_dividends as dividend_fixture
import test_research_portfolio as portfolio_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_protocol as protocol_fixture
import test_research_source_audit as audit_fixture


def enable(evidence):
    evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = deferred_tax.POLICY


def debit(date, amount=20, identity="TAX-1", clock="00:40:00"):
    return {"debit_id": identity, "event_id": "DIV-1", "date": date, "posted_at_utc": date + "T" + clock + "Z",
            "amount_cny": amount, "currency": "CNY", "source_reference": "SYNTHETIC_ACTUAL_TAX_DEBIT"}


def attach(payload):
    dividend_fixture.attach(payload)
    dates = sorted({row["date"] for row in payload["market"]["rows"]})
    for source in payload["arms"].values():
        source["dividend_receipts"][0].update(tax_withheld_cny=0, net_cny=100)
        source["dividend_tax_debits_complete"] = True
        source["dividend_tax_debits"] = [debit(dates[6])]
    reseal(payload)


def reseal(payload):
    dividend_fixture.reseal(payload)
    for source in payload["arms"].values():
        if "dividend_tax_debits" in source:
            source["dividend_tax_debits_sha256"] = portfolio.digest(source["dividend_tax_debits"])


class ResearchDeferredDividendTaxTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        self.spec, self.evidence = self.fixture.spec, self.fixture.documents
        self.evidence["execution"]["portfolio_ledger"] = portfolio_fixture.config()
        enable(self.evidence)
        self.fixture.save_document("execution")
        self.payload = portfolio_fixture.fixture_payload(self.spec, self.evidence)
        self.dates = sorted({row["date"] for row in self.payload["market"]["rows"]})
        attach(self.payload)

    def source(self):
        return self.payload["arms"]["A_BASELINE"]

    def generate(self):
        reseal(self.payload)
        return portfolio.generate(self.spec, self.evidence, self.payload)

    def arm(self):
        return self.generate()["arms"]["A_BASELINE"]

    def late_assessment(self, date_index=5, clock="00:30:00"):
        for source in self.payload["arms"].values():
            source["dividend_tax_assessments"][0]["known_at_utc"] = self.dates[date_index] + "T" + clock + "Z"

    def test_known_tax_is_not_expensed_twice_at_assessment_and_actual_debit(self):
        arm = self.arm()
        self.assertEqual("COMPLETE_DESCRIPTIVE_ONLY", arm["status"])
        self.assertEqual(9974.5, arm["daily"][2]["nav_cny"])
        self.assertEqual(9094.5, arm["daily"][4]["cash_cny"])
        self.assertEqual(20, arm["daily"][4]["dividend_tax_liability_cny"])
        self.assertEqual(9074.5, arm["daily"][6]["cash_cny"])
        self.assertEqual(0, arm["daily"][6]["dividend_tax_liability_cny"])
        self.assertTrue(all(row["nav_cny"] == 9974.5 for row in arm["daily"][2:]))
        self.assertAlmostEqual(-.255, arm["risk"]["total_return_pct"])
        self.assertEqual(-20, arm["dividend_book"]["tax_debit_settlements"][0]["signed_amount_cny"])
        self.assertEqual([], arm["dividend_book"]["tax_gap_history"])

    def test_partial_withholding_then_debit_only_consumes_remaining_liability(self):
        for source in self.payload["arms"].values():
            source["dividend_receipts"][0].update(tax_withheld_cny=5, net_cny=95)
            source["dividend_tax_debits"][0]["amount_cny"] = 15
        arm = self.arm()
        self.assertEqual(9089.5, arm["daily"][4]["cash_cny"])
        self.assertEqual(15, arm["daily"][4]["dividend_tax_liability_cny"])
        self.assertEqual(9074.5, arm["daily"][6]["cash_cny"])
        self.assertAlmostEqual(-.255, arm["risk"]["total_return_pct"])

    def test_late_final_tax_updates_current_nav_without_reconstructing_history(self):
        self.late_assessment()
        arm = self.arm()
        self.assertEqual("DIVIDEND_TAX_HISTORY_INCOMPLETE", arm["status"])
        self.assertIsNone(arm["daily"][4]["nav_cny"])
        self.assertEqual(9974.5, arm["daily"][5]["nav_cny"])
        self.assertEqual(20, arm["daily"][5]["dividend_tax_liability_cny"])
        self.assertEqual([], arm["daily"][5]["unresolved_dividend_tax_events"])
        self.assertEqual(["DIV-1"], arm["daily"][4]["unresolved_dividend_tax_events"])
        self.assertTrue(all(row["performance_nav_cny"] is None for row in arm["daily"][2:]))
        self.assertIsNone(arm["risk"]["total_return_pct"])
        self.assertTrue(arm["dividend_book"]["current_tax_resolved"])
        self.assertTrue(arm["dividend_book"]["tax_gap_history"])
        self.late_assessment(5, "07:03:00")
        arm = self.arm()
        self.assertIsNone(arm["daily"][5]["nav_before_external_flow_cny"])
        self.assertEqual(9974.5, arm["daily"][5]["nav_cny"])
        self.assertIsNone(arm["daily"][5]["performance_nav_cny"])

    def test_debit_before_final_assessment_keeps_actual_cash_and_does_not_infer_final_tax(self):
        self.late_assessment(6, "00:50:00")
        arm = self.arm()
        journal = arm["dividend_book"]["tax_assessment_journal"][0]
        self.assertEqual(20, journal["already_paid_cny"])
        self.assertEqual(0, journal["liability_after_cny"])
        self.assertEqual(9074.5, arm["daily"][6]["cash_cny"])
        for source in self.payload["arms"].values():
            source["dividend_tax_assessments"] = []
        arm = self.arm()
        self.assertEqual("DIVIDEND_TAX_UNRESOLVED", arm["status"])
        self.assertEqual(9074.5, arm["daily"][-1]["cash_cny"])
        self.assertIsNone(arm["daily"][-1]["dividend_tax_liability_cny"])

    def test_no_actual_debit_does_not_create_a_deduction_or_forgive_known_tax(self):
        for source in self.payload["arms"].values():
            source["dividend_tax_debits"] = []
        arm = self.arm()
        self.assertEqual(9094.5, arm["daily"][-1]["cash_cny"])
        self.assertEqual(20, arm["dividend_book"]["ending_tax_liability_cny"])
        self.assertEqual([], arm["dividend_book"]["tax_debit_settlements"])
        for source in self.payload["arms"].values():
            source["dividend_tax_assessments"][0]["final_tax_cny"] = 0
        self.assertAlmostEqual(-.055, self.arm()["risk"]["total_return_pct"])
        self.source()["dividend_tax_debits_complete"] = False
        self.assertIn("DIVIDEND_TAX_DEBIT_RECORDS_INCOMPLETE", self.arm()["blocking_reasons"])

    def test_invalid_phase_dates_currency_values_and_unknown_account_do_not_pass(self):
        original = copy.deepcopy(self.payload)
        changes = (("posted_at_utc", self.dates[6] + "T02:00:00Z"), ("posted_at_utc", self.dates[4] + "T07:01:00Z"),
                   ("date", self.dates[5]), ("currency", "USD"), ("amount_cny", .001),
                   ("amount_cny", False), ("event_id", "ANOTHER_ACCOUNT"))
        for key, value in changes:
            self.payload = copy.deepcopy(original)
            self.source()["dividend_tax_debits"][0][key] = value
            with self.assertRaises(ValueError):
                self.generate()
        self.payload = copy.deepcopy(original)
        self.late_assessment(5, "02:00:00")
        with self.assertRaisesRegex(ValueError, "盘中"):
            self.generate()

    def test_duplicate_debit_wrong_hash_and_overpayment_are_rejected(self):
        source = self.source()
        source["dividend_tax_debits_sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "checksum"):
            portfolio.generate(self.spec, self.evidence, self.payload)
        source["dividend_tax_debits"].append(copy.deepcopy(source["dividend_tax_debits"][0]))
        with self.assertRaisesRegex(ValueError, "ID无效或重复"):
            self.generate()
        source["dividend_tax_debits"].pop()
        source["dividend_receipts"][0].update(tax_withheld_cny=5, net_cny=95)
        with self.assertRaisesRegex(ValueError, "超过"):
            self.generate()

    def test_split_debits_reduce_liability_only_by_their_actual_amounts(self):
        for source in self.payload["arms"].values():
            source["dividend_tax_debits"] = [debit(self.dates[6], 8, clock="00:30:00"), debit(self.dates[6], 12, "TAX-2", "00:40:00")]
        arm = self.arm()
        self.assertEqual(2, len(arm["dividend_book"]["tax_debit_settlements"]))
        self.assertEqual(0, arm["daily"][6]["dividend_tax_liability_cny"])
        self.assertEqual(9074.5, arm["daily"][6]["cash_cny"])
        self.late_assessment(6, "00:50:00")
        self.source()["dividend_tax_assessments"][0]["final_tax_cny"] = 10
        with self.assertRaisesRegex(ValueError, "退税/更正"):
            self.generate()

    def test_known_unpaid_tax_is_reserved_for_a_later_buy_without_double_subtracting_nav(self):
        for source in self.payload["arms"].values():
            source["dividend_tax_debits"] = []
        dividend_fixture.ResearchDividendsTest.add_second_buy(self, 4)
        for source in self.payload["arms"].values():
            source["orders"][1]["decision_limit_price"] = 90.65
        arm = self.arm()
        row = arm["pretrade_review"]["orders"][1]
        self.assertEqual(9094.5, row["cash_before_cny"])
        self.assertEqual(-20, row["dividend_net_receivable_cny"])
        self.assertEqual(20, row["dividend_tax_cash_reserve_cny"])
        self.assertAlmostEqual(15.9, row["stress_cash_after_cny"])
        self.assertIn("INSUFFICIENT_CASH_AFTER_DIVIDEND_TAX_RESERVE", row["breaches"])
        self.assertNotIn("INSUFFICIENT_LIMIT_PRICE_RESERVED_CASH", row["breaches"])

    def test_preopen_debit_is_reflected_once_in_same_day_buy_cash_and_snapshot_clock(self):
        dividend_fixture.ResearchDividendsTest.add_second_buy(self, 5)
        arm = self.arm()
        row = arm["pretrade_review"]["orders"][1]
        self.assertEqual(9074.5, row["cash_before_cny"])
        self.assertEqual(0, row["dividend_tax_cash_reserve_cny"])
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", row["status"])
        source = self.source()
        snapshot = source["pretrade_snapshots"][1]
        snapshot["as_of_utc"] = snapshot["as_of_utc"].replace("01:31", "00:30")
        source["orders"][1]["submitted_at_utc"] = source["orders"][1]["submitted_at_utc"].replace("01:31", "00:31")
        source["pretrade_snapshots_sha256"] = portfolio.digest(source["pretrade_snapshots"])
        row = self.arm()["pretrade_review"]["orders"][1]
        self.assertEqual("INPUT_GAPS", row["status"])
        self.assertIn("未来盘前税款", row["detail"])

    def test_tax_cash_debit_cannot_borrow_later_funding_and_same_second_is_rejected(self):
        flow_fixture.enable(self.evidence)
        withdrawal = flow_fixture.flow(self.dates[5], 9090, "WITHDRAWAL")
        deposit = flow_fixture.flow(self.dates[6], 100, identity="FLOW-2")
        deposit["posted_at_utc"] = self.dates[6] + "T07:02:00Z"
        flow_fixture.receipts(self.payload, [withdrawal, deposit])
        with self.assertRaisesRegex(ValueError, "递延税扣款现金不足"):
            self.generate()
        for source in self.payload["arms"].values():
            source["dividend_tax_debits"][0]["posted_at_utc"] = self.dates[6] + "T07:03:00Z"
        self.assertEqual(984.5, self.arm()["daily"][6]["nav_cny"])
        deposit["posted_at_utc"] = self.dates[6] + "T07:04:00Z"
        flow_fixture.receipts(self.payload, [withdrawal, deposit])
        with self.assertRaisesRegex(ValueError, "递延税扣款现金不足"):
            self.generate()
        deposit["posted_at_utc"] = self.dates[6] + "T07:03:00Z"
        flow_fixture.receipts(self.payload, [withdrawal, deposit])
        with self.assertRaisesRegex(ValueError, "同秒"):
            self.generate()

    def test_assessment_and_debit_same_second_are_not_arbitrarily_ordered(self):
        self.late_assessment(6, "00:40:00")
        with self.assertRaisesRegex(ValueError, "同秒"):
            self.generate()
        self.late_assessment(6, "07:03:00")
        for source in self.payload["arms"].values():
            source["dividend_tax_debits"][0]["posted_at_utc"] = self.dates[6] + "T07:03:00Z"
        with self.assertRaisesRegex(ValueError, "同秒"):
            self.generate()

    def test_equity_gross_weight_excludes_dividend_receivables(self):
        self.evidence["execution"]["portfolio_ledger"]["max_gross_weight_pct"] = 9.5
        arm = self.arm()
        row = arm["daily"][2]
        self.assertAlmostEqual(900 / 9974.5 * 100, row["gross_weight_pct"])
        self.assertAlmostEqual(sum(item["weight_pct"] for item in row["positions"]), row["gross_weight_pct"])
        self.assertFalse(any(item["date"] == self.dates[2] and item["type"] == "CLOSE_GROSS_WEIGHT_OR_POSITION_COUNT" for item in arm["limit_breaches"]))

    def test_current_resolution_does_not_rewrite_early_pretrade_or_restore_full_returns(self):
        self.late_assessment()
        dividend_fixture.ResearchDividendsTest.add_second_buy(self, 5)
        arm = self.arm()
        self.assertTrue(all(row["status"] == "CHECKED_DECLARATIONS_ONLY" for row in arm["pretrade_review"]["orders"]))
        self.assertEqual("DIVIDEND_TAX_HISTORY_INCOMPLETE", arm["status"])
        self.assertIsNone(arm["risk"]["total_return_pct"])
        self.assertFalse(self.generate()["eligible_for_adoption"])

    def test_future_assessment_and_unpublished_debit_do_not_become_visible_early(self):
        calendar = self.evidence["calendar"]["sessions"]
        future = calendar[calendar.index(self.dates[-1]) + 1]
        for source in self.payload["arms"].values():
            source["dividend_tax_assessments"][0]["known_at_utc"] = future + "T00:30:00Z"
        arm = self.arm()
        self.assertEqual("DIVIDEND_TAX_UNRESOLVED", arm["status"])
        self.assertEqual([], arm["dividend_book"]["tax_assessment_journal"])
        for source in self.payload["arms"].values():
            source["dividend_tax_assessments"][0]["known_at_utc"] = self.dates[2] + "T00:00:00Z"
        self.evidence["execution"]["portfolio_source_audit"] = audit_fixture.policy()
        self.source()["dividend_tax_debits"][0].update(date=self.dates[-1], posted_at_utc=self.dates[-1] + "T07:01:00Z")
        reseal(self.payload)
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        review = source_audit.audit(self.spec, self.evidence, self.payload, self.dates)
        self.assertIn("DECLARED_TIME_INVALID", {row["code"] for row in review["components"]["arms.A_BASELINE"]["issues"]})

    def test_previous_policy_does_not_silently_accept_deferred_tax(self):
        self.evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = dividends.POLICY
        with self.assertRaisesRegex(ValueError, "延后/部分扣税"):
            self.generate()


class RegisteredDeferredDividendTaxTest(unittest.TestCase):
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
            attach(source)
        return inputs

    def test_pipeline_preserves_every_window_and_all_tax_receipts_without_adopting(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output, inputs = self.fixture.root / "runs", self.inputs(spec, evidence)
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        self.assertEqual(5, len(report["scopes"]))
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        for scope in report["scopes"].values():
            arm = scope["report"]["arms"]["A_BASELINE"]
            self.assertEqual(1, len(arm["dividend_book"]["tax_assessment_journal"]))
            self.assertEqual(-20, arm["dividend_book"]["tax_debit_settlements"][0]["signed_amount_cny"])
            self.assertAlmostEqual(-.255, arm["risk"]["total_return_pct"])
        self.assertIn("research_deferred_dividend_tax.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_change_tax_policy_after_viewing(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_ledger"]["corporate_action_policy"] = dividends.POLICY
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        changed_spec, changed_evidence = pipeline.context(changed)
        inputs = self.inputs(changed_spec, changed_evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
