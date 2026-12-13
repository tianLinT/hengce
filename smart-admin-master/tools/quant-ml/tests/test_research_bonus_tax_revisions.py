"""Synthetic revision chains and explicit refunds; no production tax advice or source certification."""

import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_bonus_tax as original_tax
import research_bonus_tax_revisions as revisions
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_source_audit as source_audit
import test_research_bonus_tax as tax_fixture
import test_research_cash_flows as flows_fixture
import test_research_portfolio as fixture
import test_research_pretrade_risk as pretrade_fixture
import test_research_protocol as protocol_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_source_audit as audit_fixture


def enable(evidence):
    evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = revisions.POLICY


def revision(date, previous=20, revised=10, due=10, sequence=1, identity="REV-1", clock="00:30:00"):
    return {"revision_id": identity, "event_id": "BONUS-1", "sequence": sequence, "date": date,
            "previous_final_tax_cny": previous, "revised_final_tax_cny": revised, "refund_entitlement_cny": due,
            "known_at_utc": date + "T" + clock + "Z", "source_reference": "SYNTHETIC_ACCOUNT_REVISION_AND_CLAIM"}


def refund(date, amount=10, identity="REFUND-1", revision_id="REV-1", clock="00:45:00", known="00:50:00"):
    return {"refund_id": identity, "event_id": "BONUS-1", "revision_id": revision_id, "date": date,
            "posted_at_utc": date + "T" + clock + "Z", "known_at_utc": date + "T" + known + "Z", "amount_cny": amount,
            "currency": "CNY", "debit_allocations": [{"debit_id": "TAX-1", "amount_cny": amount}],
            "source_reference": "SYNTHETIC_ACTUAL_REFUND"}


def attach(payload):
    tax_fixture.attach(payload)
    dates = sorted({row["date"] for row in payload["market"]["rows"]})
    for source in payload["arms"].values():
        source.update(bonus_tax_revisions_complete=True, bonus_tax_refunds_complete=True,
                      bonus_tax_revisions=[revision(dates[5])], bonus_tax_refunds=[refund(dates[6])])
    reseal(payload)


def reseal(payload):
    tax_fixture.reseal(payload)
    for source in payload["arms"].values():
        for key in ("bonus_tax_revisions", "bonus_tax_refunds"):
            source[key + "_sha256"] = portfolio.digest(source[key])


class ResearchBonusTaxRevisionsTest(unittest.TestCase):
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

    def arm(self):
        reseal(self.payload)
        return portfolio.generate(self.spec, self.evidence, self.payload)["arms"]["A_BASELINE"]

    def test_revision_creates_non_cash_claim_and_actual_refund_does_not_create_second_gain(self):
        before = copy.deepcopy(self.payload)
        arm = self.arm()
        self.assertEqual(9974.5, arm["daily"][4]["nav_cny"])
        self.assertEqual(9984.5, arm["daily"][5]["nav_cny"])
        self.assertEqual(8974.5, arm["daily"][5]["cash_cny"])
        self.assertEqual(10, arm["daily"][5]["bonus_tax_refund_receivable_cny"])
        self.assertEqual(0, arm["daily"][5]["bonus_tax_liability_cny"])
        self.assertEqual(9984.5, arm["daily"][6]["nav_cny"])
        self.assertEqual(8984.5, arm["daily"][6]["cash_cny"])
        self.assertEqual(20, arm["daily"][6]["bonus_tax_paid_cny"])
        self.assertEqual(10, arm["daily"][6]["bonus_tax_net_paid_cny"])
        self.assertEqual(10, arm["daily"][6]["bonus_tax_refunded_cny"])
        self.assertAlmostEqual(-.155, arm["risk"]["total_return_pct"])
        self.assertEqual(0, arm["net_external_flow_cny"])
        self.assertFalse(arm["eligible_for_adoption"])
        self.assertEqual(before, self.payload)

    def test_missing_cash_refund_preserves_receivable_and_partial_refunds_settle_only_actual_amount(self):
        self.source()["bonus_tax_refunds"] = []
        arm = self.arm()
        self.assertEqual(8974.5, arm["daily"][-1]["cash_cny"])
        self.assertEqual(10, arm["bonus_share_book"]["ending_tax_refund_receivable_cny"])
        self.source()["bonus_tax_refunds"] = [refund(self.dates[6], 4), refund(self.dates[7], 6, "REFUND-2")]
        arm = self.arm()
        self.assertEqual(6, arm["daily"][6]["bonus_tax_refund_receivable_cny"])
        self.assertEqual(8984.5, arm["daily"][7]["cash_cny"])

    def test_unpaid_tax_reduction_changes_liability_without_inventing_refund(self):
        self.source()["bonus_tax_debits"] = []
        self.source()["bonus_tax_revisions"][0]["refund_entitlement_cny"] = 0
        self.source()["bonus_tax_refunds"] = []
        arm = self.arm()
        self.assertEqual(8994.5, arm["daily"][5]["cash_cny"])
        self.assertEqual(10, arm["daily"][5]["bonus_tax_liability_cny"])
        self.assertEqual(0, arm["daily"][5]["bonus_tax_refund_receivable_cny"])
        self.assertEqual(9984.5, arm["daily"][5]["nav_cny"])

    def test_upward_revision_and_additional_debit_do_not_repeat_tax_expense(self):
        self.source()["bonus_tax_revisions"] = [revision(self.dates[5], revised=30, due=0)]
        self.source()["bonus_tax_refunds"] = []
        self.source()["bonus_tax_debits"].append(tax_fixture.debit(self.dates[6], 10, "TAX-2"))
        arm = self.arm()
        self.assertEqual(9964.5, arm["daily"][5]["nav_cny"])
        self.assertEqual(10, arm["daily"][5]["bonus_tax_liability_cny"])
        self.assertEqual(9964.5, arm["daily"][6]["nav_cny"])
        self.assertEqual(30, arm["daily"][6]["bonus_tax_paid_cny"])

    def test_refund_then_increased_final_tax_tracks_gross_net_and_refunded_amounts(self):
        self.source()["bonus_tax_revisions"].append(revision(self.dates[7], 10, 15, 0, 2, "REV-2"))
        self.source()["bonus_tax_debits"].append(tax_fixture.debit(self.dates[8], 5, "TAX-2"))
        arm = self.arm()
        self.assertEqual(5, arm["daily"][7]["bonus_tax_liability_cny"])
        self.assertEqual(25, arm["daily"][8]["bonus_tax_paid_cny"])
        self.assertEqual(10, arm["daily"][8]["bonus_tax_refunded_cny"])
        self.assertEqual(15, arm["daily"][8]["bonus_tax_net_paid_cny"])
        self.assertEqual(9979.5, arm["daily"][8]["nav_cny"])

    def test_outstanding_claim_reduction_requires_new_revision_and_current_refund_reference(self):
        self.source()["bonus_tax_revisions"].append(revision(self.dates[6], 10, 15, 5, 2, "REV-2"))
        with self.assertRaisesRegex(ValueError, "当前生效"):
            self.arm()
        self.source()["bonus_tax_refunds"] = [refund(self.dates[7], 5, revision_id="REV-2")]
        arm = self.arm()
        self.assertEqual(5, arm["daily"][6]["bonus_tax_refund_receivable_cny"])
        self.assertEqual(9979.5, arm["daily"][7]["nav_cny"])

    def test_late_original_tax_history_is_not_repaired_by_later_revision_or_refund(self):
        self.source()["bonus_tax_assessments"][0]["known_at_utc"] = self.dates[3] + "T00:30:00Z"
        arm = self.arm()
        self.assertEqual(9984.5, arm["daily"][-1]["nav_cny"])
        self.assertIsNone(arm["daily"][2]["nav_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])
        self.assertEqual("BONUS_TAX_HISTORY_INCOMPLETE", arm["status"])

    def test_revision_sequence_previous_value_and_visibility_cannot_be_changed(self):
        row = self.source()["bonus_tax_revisions"][0]
        original = copy.deepcopy(row)
        for key, value in (("sequence", 2), ("sequence", True), ("previous_final_tax_cny", 21),
                           ("known_at_utc", self.dates[1] + "T00:00:00Z"), ("refund_entitlement_cny", 11),
                           ("revised_final_tax_cny", -.01), ("revised_final_tax_cny", .001), ("source_reference", "")):
            row[key] = value
            with self.assertRaises(ValueError):
                self.arm()
            row.update(original)

    def test_duplicate_revision_or_refund_and_same_cash_identity_are_rejected(self):
        self.source()["bonus_tax_revisions"].append(copy.deepcopy(self.source()["bonus_tax_revisions"][0]))
        with self.assertRaisesRegex(ValueError, "重复"):
            self.arm()
        self.source()["bonus_tax_revisions"].pop()
        self.source()["bonus_tax_refunds"].append(copy.deepcopy(self.source()["bonus_tax_refunds"][0]))
        with self.assertRaisesRegex(ValueError, "重复"):
            self.arm()
        self.source()["bonus_tax_refunds"].pop()
        self.source()["bonus_tax_refunds"][0]["refund_id"] = "TAX-1"
        with self.assertRaisesRegex(ValueError, "身份冲突"):
            self.arm()

    def test_wrong_refund_allocation_amount_or_future_reference_is_rejected(self):
        row = self.source()["bonus_tax_refunds"][0]
        original = copy.deepcopy(row)
        for key, value in (("amount_cny", 11), ("currency", "USD"), ("revision_id", "OTHER"),
                           ("event_id", "OTHER"), ("known_at_utc", self.dates[7] + "T00:30:00Z"),
                           ("posted_at_utc", self.dates[6] + "T03:00:00Z")):
            row[key] = value
            with self.assertRaises(ValueError):
                self.arm()
            row.clear()
            row.update(copy.deepcopy(original))
        row["debit_allocations"][0]["debit_id"] = "UNPAID"
        with self.assertRaisesRegex(ValueError, "实际已扣款"):
            self.arm()

    def test_refund_cannot_exceed_claim_even_if_original_debit_is_larger(self):
        self.source()["bonus_tax_refunds"] = [refund(self.dates[6], 7), refund(self.dates[7], 4, "REFUND-2")]
        with self.assertRaisesRegex(ValueError, "超过明确"):
            self.arm()

    def test_refund_allocation_cannot_overdraw_one_debit_using_other_debits(self):
        self.source()["bonus_tax_assessments"][0]["final_tax_cny"] = 40
        self.source()["bonus_tax_debits"].append(tax_fixture.debit(self.dates[5], 20, "TAX-2"))
        self.source()["bonus_tax_revisions"] = [revision(self.dates[6], 40, 10, 30)]
        self.source()["bonus_tax_refunds"] = [refund(self.dates[7], 25)]
        with self.assertRaisesRegex(ValueError, "同笔实际扣款"):
            self.arm()

    def test_nonpositive_nav_after_revision_cannot_be_rescued_by_a_later_deposit(self):
        flows_fixture.enable(self.evidence)
        self.source()["bonus_tax_revisions"] = [revision(self.dates[5], revised=10000, due=0, clock="07:02:00")]
        self.source()["bonus_tax_refunds"] = []
        flow = flows_fixture.flow(self.dates[5])
        flow["posted_at_utc"] = self.dates[5] + "T07:03:00Z"
        flows_fixture.receipts(self.payload, [flow])
        with self.assertRaisesRegex(ValueError, "修订后净值非正"):
            self.arm()

    def test_after_close_revision_is_recognized_before_external_deposit_and_refund_is_neutral(self):
        flows_fixture.enable(self.evidence)
        self.source()["bonus_tax_revisions"][0]["known_at_utc"] = self.dates[5] + "T07:02:00Z"
        flow = flows_fixture.flow(self.dates[5])
        flow["posted_at_utc"] = self.dates[5] + "T07:03:00Z"
        flows_fixture.receipts(self.payload, [flow])
        arm = self.arm()
        self.assertEqual(10984.5, arm["daily"][5]["nav_cny"])
        self.assertAlmostEqual(-.155, arm["risk"]["total_return_pct"])
        for source in self.payload["arms"].values():
            source["cash_flows"][0]["posted_at_utc"] = self.dates[5] + "T07:01:30Z"
        with self.assertRaisesRegex(ValueError, "全部税务修订早于"):
            self.arm()

    def second_buy(self):
        calendar = self.evidence["calendar"]["sessions"]
        start = calendar.index(self.dates[0])
        dates = calendar[start:start + 27]
        first = next(row for row in self.evidence["observations"]["rows"] if row["partition"] == "final_holdout")
        self.evidence["observations"]["rows"].append(dict(first, observation_date=dates[5], input_cutoff=dates[5], entry_date=dates[6],
            bar_dates=dates[5:26], label_dates={str(h): dates[5 + h] for h in (5, 10, 20)}))
        for date in dates[21:26]:
            self.payload["market"]["rows"].append(dict(self.payload["market"]["rows"][-1], date=date))
        self.payload["market"]["data_cutoff"] = dates[25]
        self.payload["corporate_actions"]["coverage"]["end_date"] = dates[25]
        for source in self.payload["arms"].values():
            source["orders"].append({"order_id": "BUY-2", "sequence": 1, "security_id": 1, "observation_date": dates[5],
                "date": dates[6], "side": "BUY", "quantity": 100, "price": 5, "execution_allowed": True, "complete_order": True,
                "fees_cny": {"commission": 5}, "additional_slippage_cny": .25, "executed_at_utc": dates[6] + "T01:30:00Z"})
            source["opportunities"].append({"security_id": 1, "observation_date": dates[5], "status": "FILLED"})
        self.evidence["execution"]["portfolio_pretrade"] = pretrade_fixture.policy()
        pretrade_fixture.snapshots(self.payload, self.evidence, volume=1000)
        for source in self.payload["arms"].values():
            source["orders"][1]["decision_limit_price"] = 5
            source["pretrade_snapshots"][1]["marks"][0]["price"] = 5

    def test_preopen_actual_refund_is_replayed_once_and_does_not_use_future_receipt(self):
        self.second_buy()
        row = self.arm()["pretrade_review"]["orders"][1]
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", row["status"])
        self.assertEqual(8984.5, row["cash_before_cny"])
        self.assertEqual(9979.25, row["stress_nav_cny"])
        self.source()["pretrade_snapshots"][1]["as_of_utc"] = self.dates[6] + "T00:48:00Z"
        self.source()["orders"][1]["submitted_at_utc"] = self.dates[6] + "T00:49:00Z"
        row = self.arm()["pretrade_review"]["orders"][1]
        self.assertEqual("INPUT_GAPS", row["status"])
        self.assertIn("盘前税款", row["detail"])

    def test_unreceived_refund_does_not_pass_intraday_buy_risk(self):
        self.second_buy()
        self.source()["bonus_tax_refunds"] = []
        arm = self.arm()
        self.assertEqual("INPUT_GAPS", arm["pretrade_review"]["orders"][1]["status"])
        self.assertIn("退税应收尚未到账", arm["pretrade_review"]["orders"][1]["detail"])
        self.assertEqual(8974.5, arm["daily"][5]["cash_cny"])

    def test_old_policy_still_does_not_apply_revisions_and_complete_flags_are_required(self):
        self.source()["bonus_tax_refunds_complete"] = False
        self.assertIn("BONUS_TAX_REVISION_OR_REFUND_RECORDS_INCOMPLETE", self.arm()["blocking_reasons"])
        self.source()["bonus_tax_refunds_complete"] = True
        self.evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = original_tax.POLICY
        arm = self.arm()
        self.assertEqual(9974.5, arm["daily"][-1]["nav_cny"])
        self.assertNotIn("tax_revision_journal", arm["bonus_share_book"])

    def test_source_hash_and_refund_visibility_are_part_of_the_archive_audit(self):
        self.source()["bonus_tax_refunds_sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "checksum"):
            portfolio.generate(self.spec, self.evidence, self.payload)
        self.source()["bonus_tax_refunds"][0]["known_at_utc"] = self.dates[-1] + "T08:00:00Z"
        reseal(self.payload)
        self.evidence["execution"]["portfolio_source_audit"] = audit_fixture.policy()
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        report = source_audit.audit(self.spec, self.evidence, self.payload, self.dates)
        self.assertIn("DECLARED_TIME_INVALID", {row["code"] for row in report["components"]["arms.A_BASELINE"]["issues"]})


class RegisteredBonusTaxRevisionsTest(unittest.TestCase):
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

    def test_all_windows_seal_original_assessments_revisions_and_actual_refunds(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs, output = self.inputs(spec, evidence), self.fixture.root / "runs"
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        for scope in report["scopes"].values():
            self.assertAlmostEqual(-.155, scope["report"]["arms"]["A_BASELINE"]["risk"]["total_return_pct"])
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        self.assertIn("research_bonus_tax_revisions.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_be_retried_under_a_more_favorable_tax_policy(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_ledger"]["corporate_action_policy"] = original_tax.POLICY
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = self.inputs(spec, evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
