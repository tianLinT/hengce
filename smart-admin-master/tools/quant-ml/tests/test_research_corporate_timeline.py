"""Declared mixed-action contracts, never synthetic mixed P&L or authenticated eligibility."""

import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_corporate_timeline as timeline
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_source_audit as source_audit
import test_research_bonus_tax_revisions as bonus_fixture
import test_research_portfolio as fixture
import test_research_protocol as protocol_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_source_audit as audit_fixture


def policy():
    return {"schema_version": "hengce.quant.corporate-timeline-policy.v1", "mode": "AUDIT_ONLY_NO_MIXED_EXECUTION",
            "group_basis": "EXPLICIT_COMPLETE_COMPONENT_GROUPS", "max_events": 100, "max_timeline_rows": 10000}


def attach(payload):
    bonus_fixture.attach(payload)
    dates = sorted({row["date"] for row in payload["market"]["rows"]})
    security = payload["corporate_actions"]["coverage"]["security_ids"][0]
    payload["corporate_actions"]["events"].append({"event_id": "DIV-1", "type": "CASH_DIVIDEND", "security_id": security,
        "record_date": dates[1], "ex_date": dates[2], "pay_date": dates[4], "currency": "CNY", "gross_cash_per_share_cny": 1,
        "recognition_at_utc": dates[2] + "T00:11:00Z", "terms_known_at_utc": dates[1] + "T00:00:00Z", "source_reference": "SYNTHETIC_DIVIDEND_TERMS"})
    payload["corporate_actions"]["corporate_action_groups"] = [{"group_id": "GROUP-1", "security_id": security,
        "record_date": dates[1], "ex_date": dates[2], "known_at_utc": dates[1] + "T00:00:00Z", "source_reference": "SYNTHETIC_GROUP_PLAN",
        "components": [{"event_id": event["event_id"], "role": event["type"], "component_source_id": "SOURCE-" + event["event_id"]}
                       for event in payload["corporate_actions"]["events"]]}]
    for source in payload["arms"].values():
        source.update(dividend_records_complete=True, dividend_tax_debits_complete=True, dividend_tax_debits=[],
            dividend_tax_assessments=[{"event_id": "DIV-1", "eligible_quantity": 100, "final_tax_cny": 20,
                "known_at_utc": dates[1] + "T08:05:00Z", "source_reference": "SYNTHETIC_ACCOUNT_DIVIDEND_TAX"}],
            dividend_receipts=[{"receipt_id": "DIV-RECEIPT-1", "event_id": "DIV-1", "date": dates[4],
                "posted_at_utc": dates[4] + "T08:00:00Z", "gross_cny": 100, "tax_withheld_cny": 20, "net_cny": 80,
                "source_reference": "SYNTHETIC_ACCOUNT_DIVIDEND_CASH"}],
            corporate_action_entitlements=[{"group_id": "GROUP-1", "security_id": security, "record_date": dates[1],
                "eligible_quantity": 100, "basis": "RECORD_CLOSE_PRE_ACTION_SHARES", "known_at_utc": dates[1] + "T07:30:00Z",
                "source_reference": "SYNTHETIC_DECLARED_REGISTER_QUANTITY"}],
            corporate_action_receipt_visibility=[{"collection": "dividend_receipts", "record_id": "DIV-RECEIPT-1",
                "known_at_utc": dates[4] + "T08:01:00Z", "source_reference": "SYNTHETIC_RECEIPT_VISIBILITY"}])
    reseal(payload)


def reseal(payload):
    bonus_fixture.reseal(payload)
    corporate = payload["corporate_actions"]
    corporate["corporate_action_groups_sha256"] = portfolio.digest(corporate["corporate_action_groups"])
    for source in payload["arms"].values():
        for key in ("dividend_tax_assessments", "dividend_receipts", "dividend_tax_debits",
                    "corporate_action_entitlements", "corporate_action_receipt_visibility"):
            source[key + "_sha256"] = portfolio.digest(source[key])


class CorporateTimelineTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        self.spec, self.evidence = self.fixture.spec, self.fixture.documents
        self.evidence["execution"]["portfolio_ledger"] = fixture.config()
        bonus_fixture.enable(self.evidence)
        self.evidence["execution"][timeline.KEY] = policy()
        self.fixture.save_document("execution")
        self.payload = fixture.fixture_payload(self.spec, self.evidence)
        attach(self.payload)
        self.dates = sorted({row["date"] for row in self.payload["market"]["rows"]})

    def source(self):
        return self.payload["arms"]["A_BASELINE"]

    def group(self):
        return self.payload["corporate_actions"]["corporate_action_groups"][0]

    def audit(self):
        reseal(self.payload)
        return timeline.audit(self.evidence, self.payload, self.dates, self.evidence["calendar"]["sessions"], [1])

    def account(self):
        return self.audit()["arms"]["A_BASELINE"]

    def test_mixed_contract_audit_keeps_shared_registration_and_never_enables_execution(self):
        before = copy.deepcopy(self.payload)
        report = self.audit()
        self.assertEqual("DECLARED_CONTRACTS_CHECKED_ONLY", report["status"])
        self.assertTrue(report["mixed_event_types"])
        self.assertFalse(report["mixed_execution_supported"])
        self.assertFalse(report["actual_entitlement_replay"])
        self.assertFalse(report["eligible_for_adoption"])
        rows = report["arms"]["A_BASELINE"]["facts"]
        self.assertEqual(1, sum(row["kind"] == "RECORD_CLOSE" for row in rows))
        self.assertEqual(self.dates[4] + "T08:01:00Z", next(row["known_at_utc"] for row in rows if row["kind"] == "DIVIDEND_PAY"))
        self.assertEqual(before, self.payload)
        result = portfolio.generate(self.spec, self.evidence, self.payload)
        self.assertEqual("INCOMPLETE", result["arms"]["A_BASELINE"]["status"])
        self.assertIsNone(result["arms"]["A_BASELINE"]["risk"])
        self.assertIn("CORPORATE_ACTION_WINDOW_UNSUPPORTED", result["arms"]["A_BASELINE"]["blocking_reasons"])

    def test_cash_dividend_cannot_use_post_bonus_share_quantity(self):
        self.source()["dividend_receipts"][0].update(gross_cny=200, net_cny=180)
        report = self.account()
        self.assertEqual("DECLARED_TIMELINE_GAPS", report["status"])
        self.assertIn("送转后的股数", report["issues"][0]["detail"])

    def test_fractional_per_share_dividend_rounds_only_after_total_entitlement(self):
        self.payload["corporate_actions"]["events"][-1]["gross_cash_per_share_cny"] = .125
        for source in self.payload["arms"].values():
            source["dividend_tax_assessments"][0]["final_tax_cny"] = 2
            source["dividend_receipts"][0].update(gross_cny=12.5, tax_withheld_cny=2, net_cny=10.5)
        self.assertEqual("DECLARED_CONTRACTS_CHECKED_ONLY", self.audit()["status"])

    def test_split_component_uses_original_registration_units_without_mixed_execution(self):
        self.payload["corporate_actions"]["events"].append({"event_id": "SPLIT-1", "type": "SHARE_SPLIT", "security_id": 1,
            "record_date": self.dates[1], "effective_date": self.dates[2], "ratio_numerator": 2, "ratio_denominator": 1,
            "terms_known_at_utc": self.dates[1] + "T00:00:00Z", "source_reference": "SYNTHETIC_SPLIT_COMPONENT"})
        self.group()["components"].append({"event_id": "SPLIT-1", "role": "SHARE_SPLIT", "component_source_id": "SOURCE-SPLIT-1"})
        for source in self.payload["arms"].values():
            source["share_action_records_complete"] = True
            source["share_conversion_receipts"] = [{"receipt_id": "SPLIT-RECEIPT-1", "event_id": "SPLIT-1",
                "credited_at_utc": self.dates[2] + "T00:30:00Z", "receipt_known_at_utc": self.dates[2] + "T00:40:00Z",
                "tradable_from_date": self.dates[2], "tax_effect_cny": 0, "cash_effect_cny": 0,
                "tax_known_at_utc": self.dates[1] + "T08:00:00Z", "source_reference": "SYNTHETIC_SPLIT_RECEIPT",
                "lot_conversions": [{"buy_order_id": "BUY-1", "before_quantity": 100, "after_quantity": 200}]}]
            source["share_conversion_receipts_sha256"] = portfolio.digest(source["share_conversion_receipts"])
        report = self.audit()
        self.assertEqual("DECLARED_CONTRACTS_CHECKED_ONLY", report["status"])
        self.assertFalse(report["mixed_execution_supported"])
        self.source()["share_conversion_receipts"][0]["lot_conversions"][0]["before_quantity"] = 200
        self.source()["share_conversion_receipts_sha256"] = portfolio.digest(self.source()["share_conversion_receipts"])
        self.assertIn("共同登记股数", self.account()["issues"][0]["detail"])

    def test_group_must_cover_every_component_and_cannot_reuse_source_identity(self):
        self.group()["components"].pop()
        self.assertEqual("DECLARED_TIMELINE_GAPS", self.audit()["status"])
        attach(self.payload)
        self.group()["components"][1]["component_source_id"] = self.group()["components"][0]["component_source_id"]
        self.assertIn("同一上游权益组成", self.audit()["issues"][0]["detail"])

    def test_cross_type_event_ids_and_roles_cannot_duplicate(self):
        self.payload["corporate_actions"]["events"][-1]["event_id"] = "BONUS-1"
        self.assertIn("跨类型", self.audit()["issues"][0]["detail"])

    def test_group_ownership_and_registration_dates_are_not_borrowed(self):
        row = self.source()["corporate_action_entitlements"][0]
        original = copy.deepcopy(row)
        for key, value in (("security_id", 2), ("eligible_quantity", 200), ("eligible_quantity", True),
                           ("basis", "AFTER_BONUS_SHARES"), ("record_date", self.dates[2]),
                           ("known_at_utc", self.dates[2] + "T02:00:00Z")):
            row[key] = value
            self.assertEqual("DECLARED_TIMELINE_GAPS", self.account()["status"])
            row.update(original)

    def test_zero_entitlements_require_explicit_empty_receipts_and_no_borrowed_tax(self):
        self.source()["corporate_action_entitlements"][0]["eligible_quantity"] = 0
        self.assertEqual("DECLARED_TIMELINE_GAPS", self.account()["status"])

    def test_missing_visibility_is_a_gap_instead_of_immediate_knowledge(self):
        self.source()["corporate_action_receipt_visibility"] = []
        report = self.account()
        self.assertEqual("DECLARED_TIMELINE_GAPS", report["status"])
        self.assertIn("RECEIPT_VISIBILITY_MISSING", {row["code"] for row in report["issues"]})
        self.assertIsNone(next(row["known_at_utc"] for row in report["facts"] if row["kind"] == "DIVIDEND_PAY"))

    def test_extra_or_contradictory_visibility_is_not_a_valid_source(self):
        rows = self.source()["corporate_action_receipt_visibility"]
        rows.append({"collection": "bonus_share_receipts", "record_id": "BONUS-RECEIPT-1", "known_at_utc": self.dates[4] + "T00:41:00Z",
                     "source_reference": "SYNTHETIC_WRONG_VISIBILITY"})
        self.assertIn("冲突", self.account()["issues"][0]["detail"])
        rows[-1]["record_id"] = "OTHER"
        self.assertIn("未使用/错绑", self.account()["issues"][0]["detail"])

    def test_same_instant_cross_type_cash_is_flagged_without_sorting_into_causal_order(self):
        self.payload["corporate_actions"]["events"][-1]["pay_date"] = self.dates[6]
        for source in self.payload["arms"].values():
            source["dividend_receipts"][0].update(date=self.dates[6], posted_at_utc=self.dates[6] + "T08:00:00Z")
            source["corporate_action_receipt_visibility"][0]["known_at_utc"] = self.dates[6] + "T08:01:00Z"
            source["bonus_tax_refunds"][0].update(posted_at_utc=self.dates[6] + "T08:00:00Z", known_at_utc=self.dates[6] + "T08:01:00Z")
        report = self.account()
        self.assertEqual("DECLARED_TIMELINE_GAPS", report["status"])
        self.assertIn("SAME_INSTANT_COMPONENT_ORDER_UNKNOWN", {row["code"] for row in report["issues"]})

    def test_cross_component_receipt_id_is_not_settled_twice(self):
        self.source()["dividend_receipts"][0]["receipt_id"] = "BONUS-RECEIPT-1"
        self.source()["corporate_action_receipt_visibility"][0]["record_id"] = "BONUS-RECEIPT-1"
        self.assertIn("跨组成实际回执ID重复", self.account()["issues"][0]["detail"])

    def test_order_timeline_keeps_security_and_rejects_execution_clock_reversal(self):
        first = self.source()["orders"][0]
        second = dict(first, order_id="BUY-2", sequence=2)
        self.source()["orders"].append(second)
        report = self.account()
        orders = [row for row in report["facts"] if row["kind"] == "ORDER"]
        self.assertEqual([1, 2], [row["order_sequence"] for row in orders])
        self.assertEqual([1, 1], [row["security_id"] for row in orders])
        self.assertTrue(all(row["known_at_utc"] is None for row in orders))
        second["executed_at_utc"] = self.dates[1] + "T01:20:00Z"
        self.assertIn("实际执行时间倒退", self.account()["issues"][0]["detail"])

    def test_orphan_and_unsupported_component_sources_remain_visible_as_gaps(self):
        self.source()["share_conversion_receipts"] = [{"event_id": "OTHER"}]
        self.source()["share_conversion_receipts_sha256"] = portfolio.digest(self.source()["share_conversion_receipts"])
        self.assertIn("无对应事件类型", self.account()["issues"][0]["detail"])

    def test_missing_completeness_hash_and_source_budget_do_not_truncate_records(self):
        self.source()["dividend_records_complete"] = False
        self.assertIn("完整性未知", self.account()["issues"][0]["detail"])
        self.source()["dividend_records_complete"] = True
        self.evidence["execution"][timeline.KEY]["max_events"] = 1
        self.assertEqual("DECLARED_TIMELINE_GAPS", self.audit()["status"])
        self.evidence["execution"][timeline.KEY]["max_events"] = 100
        self.payload["corporate_actions"]["corporate_action_groups_sha256"] = "0" * 64
        report = timeline.audit(self.evidence, self.payload, self.dates, self.evidence["calendar"]["sessions"], [1])
        self.assertIn("checksum", report["issues"][0]["detail"])

    def test_missing_audit_policy_keeps_the_old_behavior(self):
        del self.evidence["execution"][timeline.KEY]
        self.assertEqual("NOT_CONFIGURED", self.audit()["status"])

    def test_policy_cannot_claim_mixed_execution_or_use_boolean_limits(self):
        self.evidence["execution"][timeline.KEY]["mode"] = "MIXED_EXECUTION_ALLOWED"
        with self.assertRaises(ValueError):
            self.audit()
        self.evidence["execution"][timeline.KEY] = dict(policy(), max_events=True)
        with self.assertRaises(ValueError):
            self.audit()

    def test_valid_empty_action_audit_can_check_contracts_without_inventing_events(self):
        payload = fixture.fixture_payload(self.spec, self.evidence)
        payload["corporate_actions"]["corporate_action_groups"] = []
        payload["corporate_actions"]["corporate_action_groups_sha256"] = portfolio.digest([])
        for source in payload["arms"].values():
            for key in ("corporate_action_entitlements", "corporate_action_receipt_visibility"):
                source[key], source[key + "_sha256"] = [], portfolio.digest([])
            for row in source["orders"]:
                row["executed_at_utc"] = row["date"] + "T01:30:00Z"
        fixture.reseal(payload)
        report = timeline.audit(self.evidence, payload, self.dates, self.evidence["calendar"]["sessions"], [1])
        self.assertEqual("DECLARED_CONTRACTS_CHECKED_ONLY", report["status"])
        self.assertEqual(0, report["declared_group_count"])

    def test_configured_audit_gap_closes_comparisons_but_preserves_arithmetic_for_review(self):
        payload = fixture.fixture_payload(self.spec, self.evidence)
        self.evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = "REJECT_ACTION_WINDOWS"
        report = portfolio.generate(self.spec, self.evidence, payload)
        arm = report["arms"]["A_BASELINE"]
        self.assertEqual("CORPORATE_TIMELINE_GAPS", arm["status"])
        self.assertIsNone(arm["risk"]["total_return_pct"])
        self.assertAlmostEqual(.8785, arm["accounting_risk_before_timeline"]["total_return_pct"])
        self.assertIsNone(report["comparisons"]["B_CALIBRATION_EV"]["net_return_delta_pp"])

    def test_group_and_visibility_clocks_are_checked_against_archive_publication(self):
        self.source()["corporate_action_receipt_visibility"][0]["known_at_utc"] = self.dates[-1] + "T08:00:00Z"
        reseal(self.payload)
        self.evidence["execution"]["portfolio_source_audit"] = audit_fixture.policy()
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        report = source_audit.audit(self.spec, self.evidence, self.payload, self.dates)
        self.assertIn("DECLARED_TIME_INVALID", {row["code"] for row in report["components"]["arms.A_BASELINE"]["issues"]})


class RegisteredCorporateTimelineTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        windows_fixture.configure(self.fixture)
        bonus_fixture.enable(self.fixture.documents)
        self.fixture.documents["execution"][timeline.KEY] = policy()
        self.fixture.save_document("execution")

    def inputs(self, spec, evidence):
        inputs = windows_fixture.payload(spec, evidence)
        for payload in inputs["scope_inputs"].values():
            attach(payload)
        return inputs

    def test_all_windows_seal_mixed_contracts_without_computing_mixed_returns(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs, output = self.inputs(spec, evidence), self.fixture.root / "runs"
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        for scope in report["scopes"].values():
            self.assertEqual("DECLARED_CONTRACTS_CHECKED_ONLY", scope["report"]["corporate_action_timeline"]["status"])
            self.assertIsNone(scope["report"]["arms"]["A_BASELINE"]["risk"])
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        self.assertIn("research_corporate_timeline.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_remove_the_timeline_audit_after_viewing_results(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        del self.fixture.documents["execution"][timeline.KEY]
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = self.inputs(spec, evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
