"""Synthetic final bonus tax, real-receipt cash sequencing, and no retroactive exemptions."""

import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_bonus_entitlements as bonus
import research_bonus_tax as bonus_tax
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_source_audit as source_audit
import test_research_bonus_entitlements as bonus_fixture
import test_research_bonus_valuations as marks_fixture
import test_research_cash_flows as flows_fixture
import test_research_portfolio as fixture
import test_research_protocol as protocol_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_source_audit as audit_fixture


def enable(evidence):
    evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = bonus_tax.POLICY


def debit(date, amount=20, identity="TAX-1", clock="00:45:00", known="00:50:00"):
    return {"debit_id": identity, "event_id": "BONUS-1", "date": date, "posted_at_utc": date + "T" + clock + "Z",
            "known_at_utc": date + "T" + known + "Z", "amount_cny": amount, "currency": "CNY", "source_reference": "SYNTHETIC_ACCOUNT_TAX_DEBIT"}


def attach(payload):
    marks_fixture.attach(payload)
    dates = sorted({row["date"] for row in payload["market"]["rows"]})
    for source in payload["arms"].values():
        source["bonus_tax_assessments"][0]["final_tax_cny"] = 20
        source["bonus_tax_debits_complete"] = True
        source["bonus_tax_debits"] = [debit(dates[4])]
    reseal(payload)


def reseal(payload):
    marks_fixture.reseal(payload)
    for source in payload["arms"].values():
        source["bonus_tax_debits_sha256"] = portfolio.digest(source["bonus_tax_debits"])


class ResearchBonusTaxTest(unittest.TestCase):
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

    def tax(self):
        return self.source()["bonus_tax_assessments"][0]

    def arm(self):
        reseal(self.payload)
        return portfolio.generate(self.spec, self.evidence, self.payload)["arms"]["A_BASELINE"]

    def test_known_nonzero_liability_and_actual_debit_do_not_charge_the_loss_twice(self):
        before = copy.deepcopy(self.payload)
        arm = self.arm()
        self.assertEqual(9974.5, arm["daily"][2]["nav_cny"])
        self.assertEqual(20, arm["daily"][2]["bonus_tax_liability_cny"])
        self.assertEqual(8994.5, arm["daily"][2]["cash_cny"])
        self.assertEqual(9974.5, arm["daily"][4]["nav_cny"])
        self.assertEqual(0, arm["daily"][4]["bonus_tax_liability_cny"])
        self.assertEqual(8974.5, arm["daily"][4]["cash_cny"])
        self.assertEqual(20, arm["daily"][4]["bonus_tax_paid_cny"])
        self.assertAlmostEqual(-.255, arm["risk"]["total_return_pct"])
        self.assertEqual(0, arm["net_external_flow_cny"])
        self.assertEqual(5, arm["fees_cny"])
        self.assertFalse(arm["eligible_for_adoption"])
        self.assertEqual(before, self.payload)

    def test_missing_debit_does_not_assume_payment_and_parts_settle_only_actual_cash(self):
        self.source()["bonus_tax_debits"] = []
        arm = self.arm()
        self.assertEqual(8994.5, arm["daily"][-1]["cash_cny"])
        self.assertEqual(20, arm["daily"][-1]["bonus_tax_cash_reserve_cny"])
        self.source()["bonus_tax_debits"] = [debit(self.dates[4], 7), debit(self.dates[5], 13, "TAX-2")]
        arm = self.arm()
        self.assertEqual(13, arm["daily"][4]["bonus_tax_liability_cny"])
        self.assertEqual(8987.5, arm["daily"][4]["cash_cny"])
        self.assertEqual(9974.5, arm["daily"][5]["nav_cny"])

    def test_missing_final_tax_stays_unknown_despite_actual_payment(self):
        self.source()["bonus_tax_assessments"] = []
        arm = self.arm()
        self.assertEqual(8974.5, arm["daily"][-1]["cash_cny"])
        self.assertEqual(9974.5, arm["daily"][-1]["gross_assets_before_all_tax_cny"])
        self.assertIsNone(arm["daily"][-1]["bonus_tax_liability_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])
        self.assertEqual("BONUS_TAX_UNRESOLVED", arm["status"])

    def test_payment_before_final_assessment_restores_current_nav_but_not_history(self):
        self.tax()["known_at_utc"] = self.dates[5] + "T00:30:00Z"
        arm = self.arm()
        self.assertIsNone(arm["daily"][4]["nav_cny"])
        self.assertEqual(9974.5, arm["daily"][5]["nav_cny"])
        self.assertIsNone(arm["daily"][5]["performance_nav_cny"])
        self.assertEqual(20, arm["bonus_share_book"]["tax_assessment_journal"][0]["already_paid_cny"])
        self.assertTrue(arm["bonus_share_book"]["current_tax_resolved"])
        self.assertEqual("BONUS_TAX_HISTORY_INCOMPLETE", arm["status"])

    def test_after_close_final_assessment_is_not_backfilled_to_the_morning(self):
        self.tax()["known_at_utc"] = self.dates[3] + "T07:02:00Z"
        arm = self.arm()
        self.assertIsNone(arm["daily"][2]["nav_cny"])
        self.assertEqual(9974.5, arm["daily"][3]["nav_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])
        self.assertEqual(self.dates[3] + "T07:02:00Z", arm["bonus_share_book"]["tax_assessment_journal"][0]["effective_at_utc"])

    def test_paid_in_excess_or_later_lower_final_assessment_requires_unsupported_refund(self):
        self.source()["bonus_tax_debits"][0]["amount_cny"] = 21
        with self.assertRaisesRegex(ValueError, "超过最终"):
            self.arm()
        self.source()["bonus_tax_debits"][0]["amount_cny"] = 20
        self.tax().update(final_tax_cny=10, known_at_utc=self.dates[5] + "T00:30:00Z")
        with self.assertRaisesRegex(ValueError, "退税"):
            self.arm()

    def test_tax_is_not_inferred_from_the_market_value_of_bonus_shares(self):
        self.tax()["final_tax_cny"] = 600
        self.source()["bonus_tax_debits"] = []
        arm = self.arm()
        self.assertEqual(9394.5, arm["daily"][2]["nav_cny"])
        self.assertEqual(600, arm["daily"][2]["bonus_tax_cash_reserve_cny"])

    def test_invalid_amount_currency_event_and_pre_credit_debit_are_rejected(self):
        row = self.source()["bonus_tax_debits"][0]
        original = copy.deepcopy(row)
        for key, value in (("amount_cny", .001), ("amount_cny", 0), ("amount_cny", True), ("amount_cny", 1e13),
                           ("currency", "USD"), ("event_id", "OTHER"), ("source_reference", ""),
                           ("posted_at_utc", self.dates[4] + "T00:20:00Z"),
                           ("known_at_utc", self.dates[5] + "T00:10:00Z"),
                           ("posted_at_utc", self.dates[4] + "T03:00:00Z")):
            with self.subTest(key=key, value=value):
                row[key] = value
                with self.assertRaises(ValueError):
                    self.arm()
                row.update(original)

    def test_duplicate_and_same_second_tax_events_are_rejected(self):
        rows = self.source()["bonus_tax_debits"]
        rows.append(copy.deepcopy(rows[0]))
        with self.assertRaisesRegex(ValueError, "重复"):
            self.arm()
        rows[-1]["debit_id"] = "TAX-2"
        with self.assertRaisesRegex(ValueError, "同秒"):
            self.arm()

    def test_zero_entitlement_cannot_accrue_or_pay_someone_elses_tax(self):
        source = self.source()
        source["orders"] = []
        source["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_NO_HOLDING")
        source["bonus_share_receipts"] = []
        source["bonus_tax_debits"] = []
        source["bonus_entitlement_marks"] = []
        self.tax()["eligible_quantity"] = 0
        with self.assertRaisesRegex(ValueError, "零登记权益"):
            self.arm()

    def test_old_policy_and_unknown_complete_flag_do_not_enable_deferred_tax(self):
        self.source()["bonus_tax_debits_complete"] = False
        self.assertIn("BONUS_TAX_DEBIT_RECORDS_INCOMPLETE", self.arm()["blocking_reasons"])
        self.source()["bonus_tax_debits_complete"] = True
        self.evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = bonus.VALUED_POLICY
        with self.assertRaisesRegex(ValueError, "最终零税"):
            self.arm()

    def second_buy(self):
        bonus_fixture.attach(self.payload)
        for source in self.payload["arms"].values():
            source["bonus_entitlement_marks"] = []
            source["bonus_tax_debits"] = []
            source["bonus_tax_assessments"][0]["final_tax_cny"] = 20
        bonus_fixture.ResearchBonusEntitlementsTest.add_second_buy(self)

    def test_pretrade_reserves_known_unpaid_tax_and_uses_net_assets(self):
        self.second_buy()
        arm = self.arm()
        row = arm["pretrade_review"]["orders"][1]
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", row["status"])
        self.assertEqual(20, row["bonus_tax_liability_cny"])
        self.assertEqual(9969.25, row["stress_nav_cny"])
        self.tax()["final_tax_cny"] = 8500
        row = self.arm()["pretrade_review"]["orders"][1]
        self.assertIn("INSUFFICIENT_CASH_AFTER_BONUS_TAX_RESERVE", row["breaches"])

    def test_preopen_cash_debit_is_replayed_once_and_its_visibility_blocks_early_snapshot(self):
        self.second_buy()
        self.source()["bonus_tax_debits"] = [debit(self.dates[2])]
        arm = self.arm()
        row = arm["pretrade_review"]["orders"][1]
        self.assertEqual(8974.5, row["cash_before_cny"])
        self.assertEqual(0, row["bonus_tax_liability_cny"])
        self.assertEqual(9969.25, row["stress_nav_cny"])
        self.source()["pretrade_snapshots"][1]["as_of_utc"] = self.dates[2] + "T00:48:00Z"
        self.source()["orders"][1]["submitted_at_utc"] = self.dates[2] + "T00:49:00Z"
        row = self.arm()["pretrade_review"]["orders"][1]
        self.assertEqual("INPUT_GAPS", row["status"])
        self.assertIn("盘前税款", row["detail"])

    def test_unknown_past_does_not_prevent_current_risk_audit_after_final_tax_is_known(self):
        self.second_buy()
        self.tax()["known_at_utc"] = self.dates[2] + "T00:45:00Z"
        arm = self.arm()
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", arm["pretrade_review"]["orders"][1]["status"])
        self.assertIsNone(arm["risk"]["total_return_pct"])
        self.assertEqual("BONUS_TAX_HISTORY_INCOMPLETE", arm["status"])

    def test_after_close_deduction_and_external_funding_are_ordered_without_double_loss(self):
        flows_fixture.enable(self.evidence)
        row = debit(self.dates[4], clock="07:02:00", known="07:02:30")
        self.source()["bonus_tax_debits"] = [row]
        flow = flows_fixture.flow(self.dates[4])
        flow["posted_at_utc"] = self.dates[4] + "T07:03:00Z"
        flows_fixture.receipts(self.payload, [flow])
        arm = self.arm()
        self.assertEqual(10974.5, arm["daily"][4]["nav_cny"])
        self.assertAlmostEqual(-.255, arm["risk"]["total_return_pct"])
        for source in self.payload["arms"].values():
            source["cash_flows"][0]["posted_at_utc"] = self.dates[4] + "T07:02:15Z"
        with self.assertRaisesRegex(ValueError, "尚不可见"):
            self.arm()

    def test_final_assessment_cannot_use_cash_debit_before_that_receipt_is_known(self):
        self.tax()["known_at_utc"] = self.dates[4] + "T00:48:00Z"
        with self.assertRaisesRegex(ValueError, "尚不可见"):
            self.arm()

    def test_cash_shortage_cannot_borrow_a_later_deposit(self):
        self.tax()["final_tax_cny"] = 9000
        self.source()["bonus_tax_debits"] = [debit(self.dates[4], 9000)]
        flows_fixture.enable(self.evidence)
        flows_fixture.receipts(self.payload, [flows_fixture.flow(self.dates[4], 10000)])
        with self.assertRaisesRegex(ValueError, "现金不足"):
            self.arm()

    def test_debit_hash_and_source_publication_include_the_receipt_known_time(self):
        self.source()["bonus_tax_debits_sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "checksum"):
            portfolio.generate(self.spec, self.evidence, self.payload)
        self.source()["bonus_tax_debits"][0]["known_at_utc"] = self.dates[-1] + "T08:00:00Z"
        reseal(self.payload)
        self.evidence["execution"]["portfolio_source_audit"] = audit_fixture.policy()
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        report = source_audit.audit(self.spec, self.evidence, self.payload, self.dates)
        self.assertIn("DECLARED_TIME_INVALID", {row["code"] for row in report["components"]["arms.A_BASELINE"]["issues"]})


class RegisteredBonusTaxTest(unittest.TestCase):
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

    def test_all_windows_preserve_tax_receipts_and_are_idempotent_not_adopted(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs, output = self.inputs(spec, evidence), self.fixture.root / "runs"
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        for scope in report["scopes"].values():
            self.assertAlmostEqual(-.255, scope["report"]["arms"]["A_BASELINE"]["risk"]["total_return_pct"])
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        self.assertIn("research_bonus_tax.py", pipeline.implementation_identity())

    def test_tax_policy_cannot_be_replaced_after_seeing_the_holdout(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_ledger"]["corporate_action_policy"] = bonus.VALUED_POLICY
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = self.inputs(spec, evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
