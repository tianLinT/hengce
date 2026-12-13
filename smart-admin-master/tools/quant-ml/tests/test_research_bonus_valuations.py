"""Synthetic explicit entitlement marks, not authenticated prices or investable proceeds."""

import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_bonus_entitlements as bonus
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_source_audit as source_audit
import test_research_bonus_entitlements as bonus_fixture
import test_research_cash_flows as flows_fixture
import test_research_portfolio as fixture
import test_research_protocol as protocol_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_source_audit as audit_fixture


def enable(evidence):
    evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = bonus.VALUED_POLICY


def attach(payload):
    bonus_fixture.attach(payload, 4)
    event = payload["corporate_actions"]["events"][0]
    dates = sorted({row["date"] for row in payload["market"]["rows"]})
    for source in payload["arms"].values():
        source["bonus_valuation_records_complete"] = True
        source["bonus_entitlement_marks"] = [{"mark_id": "MARK-" + date, "event_id": event["event_id"],
            "security_id": event["security_id"], "date": date, "bonus_quantity": 100, "gross_value_cny": 500,
            "currency": "CNY", "basis": "EXPLICIT_GROSS_ACCOUNT_ENTITLEMENT", "observed_at_utc": date + "T07:00:00Z",
            "known_at_utc": date + "T07:01:00Z", "source_reference": "SYNTHETIC_GROSS_ACCOUNT_MARK",
            "source_document_sha256": "a" * 64} for date in dates[2:4]]
    reseal(payload)


def reseal(payload):
    bonus_fixture.reseal(payload)
    for source in payload["arms"].values():
        source["bonus_entitlement_marks_sha256"] = portfolio.digest(source["bonus_entitlement_marks"])


class ResearchBonusValuationsTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        self.spec, self.evidence = self.fixture.spec, self.fixture.documents
        self.evidence["execution"]["portfolio_ledger"] = fixture.config()
        enable(self.evidence)
        self.fixture.save_document("execution")
        self.payload = fixture.fixture_payload(self.spec, self.evidence)
        self.dates = sorted({row["date"] for row in self.payload["market"]["rows"]})
        attach(self.payload)

    def source(self):
        return self.payload["arms"]["A_BASELINE"]

    def marks(self):
        return self.source()["bonus_entitlement_marks"]

    def arm(self):
        reseal(self.payload)
        return portfolio.generate(self.spec, self.evidence, self.payload)["arms"]["A_BASELINE"]

    def test_explicit_marks_preserve_value_and_are_neither_cash_nor_shares(self):
        before = copy.deepcopy(self.payload)
        arm = self.arm()
        row = arm["daily"][2]
        self.assertEqual(9994.5, row["nav_cny"])
        self.assertEqual(8994.5, row["cash_cny"])
        self.assertEqual(100, row["positions"][0]["quantity"])
        self.assertEqual(100, row["positions"][0]["tradable_quantity"])
        self.assertEqual(500, row["bonus_entitlements"]["gross_entitlement_value_cny"])
        self.assertAlmostEqual(-.055, arm["risk"]["total_return_pct"])
        self.assertEqual([], arm["bonus_share_book"]["valuation_gap_history"])
        self.assertFalse(arm["bonus_share_book"]["entitlement_marks"][0]["cash_usable"])
        self.assertEqual(before, self.payload)

    def test_varying_and_explicit_zero_values_are_retained_without_price_imputation(self):
        self.marks()[0]["gross_value_cny"] = 490
        self.marks()[1]["gross_value_cny"] = 0
        arm = self.arm()
        self.assertEqual(9984.5, arm["daily"][2]["nav_cny"])
        self.assertEqual(9494.5, arm["daily"][3]["nav_cny"])
        self.assertTrue(arm["daily"][3]["bonus_entitlements"]["net_assets_known"])
        self.assertEqual(9994.5, arm["daily"][4]["nav_cny"])

    def test_missing_daily_mark_is_not_carried_forward_or_backfilled_after_credit(self):
        self.marks().pop(1)
        arm = self.arm()
        self.assertEqual(9994.5, arm["daily"][2]["nav_cny"])
        self.assertIsNone(arm["daily"][3]["nav_cny"])
        self.assertEqual(9994.5, arm["daily"][4]["nav_cny"])
        self.assertIsNone(arm["daily"][4]["performance_nav_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])
        self.assertEqual("BONUS_VALUATION_HISTORY_INCOMPLETE", arm["status"])

    def test_claim_exposure_counts_towards_single_and_gross_weights(self):
        self.evidence["execution"]["portfolio_ledger"].update(max_position_weight_pct=7, max_gross_weight_pct=7)
        arm = self.arm()
        position = arm["daily"][2]["positions"][0]
        self.assertEqual(500, position["market_value_cny"])
        self.assertEqual(1000, position["risk_exposure_value_cny"])
        self.assertGreater(position["weight_pct"], 10)
        reasons = {row["type"] for row in arm["limit_breaches"] if row["date"] == self.dates[2]}
        self.assertEqual({"CLOSE_SINGLE_POSITION_WEIGHT", "CLOSE_GROSS_WEIGHT_OR_POSITION_COUNT"}, reasons)

    def test_claim_survives_original_sale_and_does_not_require_original_stock_mark(self):
        bonus_fixture.ResearchBonusEntitlementsTest.sell(self, 2)
        self.payload["market"]["rows"] = [row for row in self.payload["market"]["rows"] if row["date"] != self.dates[3]]
        arm = self.arm()
        row = arm["daily"][3]
        self.assertEqual(9988.75, row["nav_cny"])
        self.assertEqual(0, row["positions"][0]["quantity"])
        self.assertEqual(500, row["positions"][0]["risk_exposure_value_cny"])
        self.assertEqual(100, arm["daily"][4]["positions"][0]["quantity"])

    def test_unknown_tax_still_blocks_nav_even_with_complete_gross_marks(self):
        self.source()["bonus_tax_assessments"] = []
        arm = self.arm()
        self.assertEqual(500, arm["daily"][2]["bonus_entitlements"]["gross_entitlement_value_cny"])
        self.assertIsNone(arm["daily"][2]["nav_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])

    def test_rights_mark_does_not_replace_missing_raw_held_stock_valuation(self):
        self.payload["market"]["rows"] = [row for row in self.payload["market"]["rows"] if row["date"] != self.dates[2]]
        arm = self.arm()
        self.assertEqual(500, arm["daily"][2]["bonus_entitlements"]["gross_entitlement_value_cny"])
        self.assertIsNone(arm["daily"][2]["positions"][0]["market_value_cny"])
        self.assertIsNone(arm["daily"][2]["nav_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])

    def test_large_non_cash_entitlement_mark_does_not_finance_an_actual_buy(self):
        bonus_fixture.ResearchBonusEntitlementsTest.add_second_buy(self)
        self.marks()[0]["gross_value_cny"] = 100000
        order = self.source()["orders"][1]
        order.update(quantity=1800, fees_cny={"commission": 9}, additional_slippage_cny=4.5)
        for row in self.payload["market"]["rows"]:
            if row["date"] == self.dates[2]:
                row.update(volume=100000, amount=500000)
        with self.assertRaisesRegex(ValueError, "现金不足"):
            self.arm()

    def test_stale_future_and_next_business_day_visibility_are_rejected(self):
        mark = self.marks()[0]
        original = copy.deepcopy(mark)
        for key, value in (("observed_at_utc", self.dates[1] + "T07:00:00Z"),
                           ("observed_at_utc", self.dates[2] + "T06:59:00Z"),
                           ("known_at_utc", self.dates[3] + "T00:00:00Z"),
                           ("known_at_utc", self.dates[2] + "T06:59:00Z")):
            mark[key] = value
            with self.assertRaisesRegex(ValueError, "当日收盘"):
                self.arm()
            mark.update(original)

    def test_wrong_event_quantity_basis_currency_and_amount_do_not_pass(self):
        mark = self.marks()[0]
        original = copy.deepcopy(mark)
        for key, value in (("event_id", "OTHER"), ("security_id", 2), ("bonus_quantity", 101),
                           ("bonus_quantity", True), ("currency", "USD"), ("basis", "RAW_STOCK_CLOSE"),
                           ("gross_value_cny", -1), ("gross_value_cny", .001), ("gross_value_cny", 1e13),
                           ("source_document_sha256", "invalid"), ("source_reference", "")):
            with self.subTest(field=key, value=value):
                mark[key] = value
                with self.assertRaises(ValueError):
                    self.arm()
                mark.update(original)

    def test_duplicate_mark_or_credit_date_value_cannot_be_selected_as_better_revision(self):
        self.marks().append(dict(self.marks()[0], mark_id="SECOND-MARK"))
        with self.assertRaisesRegex(ValueError, "同日"):
            self.arm()
        self.marks().pop()
        self.marks()[0]["date"] = self.dates[4]
        with self.assertRaisesRegex(ValueError, "到账前"):
            self.arm()

    def test_zero_entitlement_cannot_import_someone_elses_valuation(self):
        source = self.source()
        source["orders"] = []
        source["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_NO_HOLDING")
        source["bonus_share_receipts"] = []
        source["bonus_tax_assessments"] = []
        with self.assertRaisesRegex(ValueError, "未使用"):
            self.arm()

    def test_old_policy_does_not_start_valuing_pending_rights_and_complete_flag_is_required(self):
        self.source()["bonus_valuation_records_complete"] = False
        self.assertIn("BONUS_VALUATION_RECORDS_INCOMPLETE", self.arm()["blocking_reasons"])
        self.source()["bonus_valuation_records_complete"] = True
        self.evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = bonus.POLICY
        arm = self.arm()
        self.assertIsNone(arm["daily"][2]["nav_cny"])
        self.assertNotIn("entitlement_marks", arm["bonus_share_book"])

    def test_pretrade_cannot_use_a_mark_published_after_that_days_close(self):
        bonus_fixture.ResearchBonusEntitlementsTest.add_second_buy(self)
        arm = self.arm()
        row = arm["pretrade_review"]["orders"][1]
        self.assertEqual("INPUT_GAPS", row["status"])
        self.assertEqual(9989.25, arm["daily"][2]["nav_cny"])
        self.assertEqual(200, arm["daily"][2]["positions"][0]["quantity"])
        self.assertIsNotNone(arm["daily"][2]["nav_cny"])

    def test_external_flow_after_mark_is_cash_neutral_but_earlier_or_same_second_is_rejected(self):
        flows_fixture.enable(self.evidence)
        row = flows_fixture.flow(self.dates[2])
        flows_fixture.receipts(self.payload, [row])
        arm = self.arm()
        self.assertEqual(10994.5, arm["daily"][2]["nav_cny"])
        self.assertAlmostEqual(-.055, arm["risk"]["total_return_pct"])
        for clock in (self.dates[2] + "T07:00:30Z", self.dates[2] + "T07:01:00Z"):
            for source in self.payload["arms"].values():
                source["cash_flows"][0]["posted_at_utc"] = clock
            with self.assertRaisesRegex(ValueError, "权益估值可见"):
                self.arm()

    def test_tampered_mark_list_and_document_publication_clock_are_checked(self):
        self.source()["bonus_entitlement_marks_sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "checksum"):
            portfolio.generate(self.spec, self.evidence, self.payload)
        self.evidence["execution"]["portfolio_source_audit"] = audit_fixture.policy()
        reseal(self.payload)
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        self.source()["bonus_entitlement_marks"][0]["known_at_utc"] = self.dates[-1] + "T08:00:00Z"
        reseal(self.payload)
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        review = source_audit.audit(self.spec, self.evidence, self.payload, self.dates)
        self.assertIn("DECLARED_TIME_INVALID", {row["code"] for row in review["components"]["arms.A_BASELINE"]["issues"]})


class RegisteredBonusValuationsTest(unittest.TestCase):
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

    def test_explicit_marks_are_sealed_in_all_windows_without_adoption(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs, output = self.inputs(spec, evidence), self.fixture.root / "runs"
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        for scope in report["scopes"].values():
            self.assertAlmostEqual(-.055, scope["report"]["arms"]["A_BASELINE"]["risk"]["total_return_pct"])
        self.assertIn("research_bonus_valuations.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_be_revalued_with_a_different_corporate_policy(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_ledger"]["corporate_action_policy"] = bonus.POLICY
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = self.inputs(spec, evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
