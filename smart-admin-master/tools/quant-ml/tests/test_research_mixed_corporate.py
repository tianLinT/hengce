"""Synthetic mixed cash/bonus accounting and causal funding checks, never real gains."""

import copy
import sys
import unittest
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_mixed_corporate as mixed
import research_corporate_registration as registration
import research_corporate_timeline as timeline
import research_pipeline as pipeline
import research_portfolio as portfolio
import test_research_corporate_registration as registration_fixture
import test_research_corporate_timeline as timeline_fixture
import test_research_cash_flows as flows_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_protocol as protocol_fixture


class MixedCorporateTest(unittest.TestCase):
    def setUp(self):
        self.base = registration_fixture.CorporateRegistrationTest()
        self.base.setUp()
        self.addCleanup(self.base.doCleanups)
        self.spec, self.evidence, self.payload, self.dates = self.base.spec, self.base.evidence, self.base.payload, self.base.dates
        self.evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = mixed.POLICY
        self.rebind()

    def rebind(self):
        self.base.base.fixture.save_document("execution")
        for source in self.payload["arms"].values():
            source["protocol_sha256"] = portfolio.digest(self.spec)
            source["execution_rules_sha256"] = self.spec["evidence"]["execution"]["sha256"]

    def source(self):
        return self.payload["arms"]["A_BASELINE"]

    def generate(self):
        timeline_fixture.reseal(self.payload)
        return portfolio.generate(self.spec, self.evidence, self.payload)

    def arm(self):
        return self.generate()["arms"]["A_BASELINE"]

    def dividend_debit(self, date, amount=10, clock="00:20:00", known="00:21:00"):
        for source in self.payload["arms"].values():
            source["dividend_receipts"][0].update(tax_withheld_cny=10, net_cny=90)
            source["dividend_tax_debits"] = [{"debit_id": "DIV-TAX-1", "event_id": "DIV-1", "date": date,
                "posted_at_utc": date + "T" + clock + "Z", "amount_cny": amount, "currency": "CNY", "source_reference": "SYNTHETIC_DIVIDEND_DEBIT"}]
            source["corporate_action_receipt_visibility"].append({"collection": "dividend_tax_debits", "record_id": "DIV-TAX-1",
                "known_at_utc": date + "T" + known + "Z", "source_reference": "SYNTHETIC_DEBIT_VISIBILITY"})

    def external(self, index, amount=1000, kind="DEPOSIT", clock="09:00:00"):
        flows_fixture.enable(self.evidence)
        self.rebind()
        row = flows_fixture.flow(self.dates[index], amount, kind)
        row["posted_at_utc"] = self.dates[index] + "T" + clock + "Z"
        for source in self.payload["arms"].values():
            source["cash_flows_complete"] = True
            source["cash_flows"] = [copy.deepcopy(row)]
            source["corporate_action_receipt_visibility"].append({"collection": "cash_flows", "record_id": "FLOW-1",
                "known_at_utc": self.dates[index] + "T" + clock + "Z", "source_reference": "SYNTHETIC_FLOW_VISIBILITY"})

    def second_buy(self):
        timeline_fixture.bonus_fixture.ResearchBonusTaxRevisionsTest.second_buy(self)
        self.base.base.fixture.save_document("observations")
        self.rebind()

    def test_shared_register_gross_assets_tax_and_cash_have_independent_hand_calculation(self):
        before = copy.deepcopy(self.payload)
        report = self.generate()
        arm = report["arms"]["A_BASELINE"]
        self.assertEqual(before, self.payload)
        self.assertEqual("COMPLETE_DESCRIPTIVE_ONLY", arm["status"])
        self.assertTrue(arm["mixed_corporate_book"]["cash_and_tax_replayed"])
        self.assertFalse(arm["buy_allowed"])
        self.assertEqual(100, arm["dividend_book"]["accruals"][0]["eligible_quantity"])
        self.assertEqual(100, arm["bonus_share_book"]["accruals"][0]["eligible_quantity"])
        ex, credit, revision, refund = (arm["daily"][index] for index in (2, 4, 5, 6))
        self.assertEqual(10054.5, ex["nav_cny"])
        self.assertEqual(500, ex["bonus_entitlements"]["gross_entitlement_value_cny"])
        self.assertEqual(20, ex["dividend_tax_liability_cny"])
        self.assertEqual(20, ex["bonus_tax_liability_cny"])
        self.assertEqual(9054.5, credit["cash_cny"])
        self.assertEqual(1000, credit["positions"][0]["market_value_cny"])
        self.assertEqual(10054.5, credit["nav_cny"])
        self.assertEqual(0, credit["dividend_gross_receivable_cny"])
        self.assertEqual(10064.5, revision["nav_cny"])
        self.assertEqual(10, revision["bonus_tax_refund_receivable_cny"])
        self.assertEqual(9064.5, refund["cash_cny"])
        self.assertEqual(revision["nav_cny"], refund["nav_cny"])
        self.assertEqual(0, refund["bonus_tax_refund_receivable_cny"])
        self.assertEqual({"1": 200}, report["corporate_action_registration"]["arms"]["A_BASELINE"]["closing_quantities"])

    def test_dividend_payment_and_bonus_credit_do_not_double_count_receivables(self):
        arm = self.arm()
        self.assertEqual(arm["daily"][3]["nav_cny"], arm["daily"][4]["nav_cny"])
        self.assertEqual(1, len(arm["dividend_book"]["cash_settlements"]))
        self.assertEqual(1, len(arm["bonus_share_book"]["credits"]))
        self.assertEqual(20, arm["daily"][4]["bonus_tax_paid_cny"])
        self.assertEqual(10, arm["daily"][6]["bonus_tax_net_paid_cny"])

    def test_missing_registration_policy_keeps_mixed_cash_uncomputed(self):
        del self.evidence["execution"][registration.KEY]
        arm = self.arm()
        self.assertEqual("INCOMPLETE", arm["status"])
        self.assertIsNone(arm["risk"])
        self.assertEqual([], arm["daily"])
        self.assertIn("MIXED_CORPORATE_PREREQUISITES_NOT_MET", arm["blocking_reasons"])

    def test_registration_or_timeline_failure_cannot_leave_positive_mixed_returns(self):
        self.source()["orders"][0]["quantity"] = 200
        arm = self.arm()
        self.assertIsNone(arm["risk"])
        self.assertEqual([], arm["daily"])
        self.source()["orders"][0]["quantity"] = 100
        self.source()["corporate_action_receipt_visibility"] = []
        self.assertEqual([], self.arm()["daily"])

    def test_old_single_component_policy_does_not_silently_accept_mixed_actions(self):
        timeline_fixture.bonus_fixture.enable(self.evidence)
        arm = self.arm()
        self.assertIsNone(arm["risk"])
        self.assertIn("CORPORATE_ACTION_WINDOW_UNSUPPORTED", arm["blocking_reasons"])

    def test_deferred_dividend_debit_and_bonus_refund_preserve_net_nav(self):
        self.dividend_debit(self.dates[6])
        arm = self.arm()
        self.assertEqual(9064.5, arm["daily"][5]["cash_cny"])
        self.assertEqual(10, arm["daily"][5]["dividend_tax_liability_cny"])
        self.assertEqual(9064.5, arm["daily"][6]["cash_cny"])
        self.assertEqual(0, arm["daily"][6]["dividend_tax_liability_cny"])
        self.assertEqual(arm["daily"][5]["nav_cny"], arm["daily"][6]["nav_cny"])

    def test_future_bonus_refund_cannot_fund_earlier_dividend_debit(self):
        self.dividend_debit(self.dates[6])
        self.evidence["execution"]["portfolio_ledger"]["initial_cash_cny"] = 1025.5
        self.external(5, 89, "WITHDRAWAL")
        # Day 5 has only one yuan left; ten yuan returns later on day 6.
        with self.assertRaisesRegex(ValueError, "现金不足"):
            self.arm()

    def test_earlier_actual_bonus_refund_can_fund_later_dividend_debit(self):
        self.dividend_debit(self.dates[6], clock="00:55:00", known="00:56:00")
        self.evidence["execution"]["portfolio_ledger"]["initial_cash_cny"] = 1025.5
        self.external(5, 89, "WITHDRAWAL")
        arm = self.arm()
        self.assertEqual(1, arm["daily"][5]["cash_cny"])
        self.assertEqual(1, arm["daily"][6]["cash_cny"])

    def test_interleaved_receipt_visibility_does_not_guess_funding_order(self):
        self.dividend_debit(self.dates[6], clock="00:47:00", known="00:51:00")
        with self.assertRaisesRegex(ValueError, "上一回执尚不可见"):
            self.arm()

    def test_after_close_visibility_overlap_does_not_anticipate_dividend_cash(self):
        self.external(4, clock="08:00:30")
        with self.assertRaisesRegex(ValueError, "上一回执尚不可见"):
            self.arm()

    def test_after_close_bonus_debit_cannot_borrow_later_dividend_receipt(self):
        self.evidence["execution"]["portfolio_ledger"]["initial_cash_cny"] = 1005.5
        for source in self.payload["arms"].values():
            source["bonus_tax_debits"][0].update(posted_at_utc=self.dates[4] + "T07:30:00Z", known_at_utc=self.dates[4] + "T07:31:00Z")
        with self.assertRaisesRegex(ValueError, "现金不足"):
            self.arm()

    def test_after_close_dividend_can_fund_later_actual_bonus_debit(self):
        self.evidence["execution"]["portfolio_ledger"]["initial_cash_cny"] = 1005.5
        for source in self.payload["arms"].values():
            source["bonus_tax_debits"][0].update(posted_at_utc=self.dates[4] + "T08:02:00Z", known_at_utc=self.dates[4] + "T08:03:00Z")
        arm = self.arm()
        self.assertEqual(60, arm["daily"][4]["cash_cny"])
        self.assertEqual(1060, arm["daily"][4]["nav_cny"])

    def test_external_deposit_is_not_mixed_corporate_return(self):
        baseline = self.arm()
        self.external(4)
        arm = self.arm()
        self.assertEqual(baseline["daily"][4]["performance_nav_cny"], arm["daily"][4]["performance_nav_cny"])
        self.assertEqual(baseline["daily"][4]["nav_cny"] + 1000, arm["daily"][4]["nav_cny"])
        expected = Decimal("10054.50") * Decimal("11064.50") / Decimal("11054.50")
        self.assertAlmostEqual(float(expected), arm["daily"][5]["performance_nav_cny"])
        self.assertEqual(1000, arm["net_external_flow_cny"])

    def test_after_close_revision_cannot_be_moved_after_external_funding(self):
        for source in self.payload["arms"].values():
            source["bonus_tax_revisions"][0]["known_at_utc"] = self.dates[5] + "T10:00:00Z"
        self.external(5)
        with self.assertRaisesRegex(ValueError, "修订早于外部资金"):
            self.arm()

    def test_late_dividend_assessment_restores_current_nav_but_not_past_performance(self):
        for source in self.payload["arms"].values():
            source["dividend_tax_assessments"][0]["known_at_utc"] = self.dates[3] + "T00:15:00Z"
        arm = self.arm()
        self.assertEqual("DIVIDEND_TAX_HISTORY_INCOMPLETE", arm["status"])
        self.assertIsNone(arm["daily"][2]["nav_cny"])
        self.assertEqual(10054.5, arm["daily"][3]["nav_cny"])
        self.assertIsNone(arm["daily"][-1]["performance_nav_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])

    def test_late_bonus_assessment_keeps_mixed_history_unknown(self):
        for source in self.payload["arms"].values():
            source["bonus_tax_assessments"][0]["known_at_utc"] = self.dates[3] + "T00:15:00Z"
        arm = self.arm()
        self.assertEqual("BONUS_TAX_HISTORY_INCOMPLETE", arm["status"])
        self.assertIsNone(arm["daily"][2]["nav_cny"])
        self.assertEqual(10054.5, arm["daily"][3]["nav_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])

    def test_missing_pending_bonus_mark_does_not_treat_bonus_as_zero(self):
        for source in self.payload["arms"].values():
            source["bonus_entitlement_marks"] = source["bonus_entitlement_marks"][1:]
        arm = self.arm()
        self.assertEqual("BONUS_VALUATION_HISTORY_INCOMPLETE", arm["status"])
        self.assertIsNone(arm["daily"][2]["nav_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])

    def test_fractional_per_share_dividend_uses_pre_action_total(self):
        self.payload["corporate_actions"]["events"][-1]["gross_cash_per_share_cny"] = .125
        for source in self.payload["arms"].values():
            source["dividend_tax_assessments"][0]["final_tax_cny"] = 2
            source["dividend_receipts"][0].update(gross_cny=12.5, tax_withheld_cny=2, net_cny=10.5)
        self.assertEqual(9985, self.arm()["daily"][4]["nav_cny"])

    def test_original_sale_after_register_keeps_both_cash_and_bonus_rights(self):
        order = self.base.sell(3)
        order.update(price=5, fees_cny={"commission": 5, "sell_tax": .5}, additional_slippage_cny=.25)
        arm = self.arm()
        self.assertEqual(100, arm["daily"][4]["positions"][0]["quantity"])
        self.assertEqual(10048.75, arm["daily"][4]["nav_cny"])
        self.assertEqual(80, arm["dividend_book"]["cash_settlements"][0]["net_cny"])

    def test_pretrade_replays_both_tax_cash_domains_once(self):
        self.dividend_debit(self.dates[6], clock="00:55:00", known="00:56:00")
        self.second_buy()
        arm = self.arm()
        row = arm["pretrade_review"]["orders"][1]
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", row["status"])
        self.assertEqual(9064.5, row["cash_before_cny"])
        self.assertEqual(10059.25, row["stress_nav_cny"])
        self.assertEqual(0, row["dividend_tax_cash_reserve_cny"])
        self.assertEqual(0, row["bonus_tax_cash_reserve_cny"])

    def test_pretrade_uses_actual_sidecar_visibility_for_dividend_debit(self):
        self.dividend_debit(self.dates[6], clock="00:55:00", known="00:59:00")
        self.second_buy()
        for source in self.payload["arms"].values():
            source["pretrade_snapshots"][1]["as_of_utc"] = self.dates[6] + "T00:58:00Z"
            source["orders"][1]["submitted_at_utc"] = self.dates[6] + "T00:58:01Z"
        row = self.arm()["pretrade_review"]["orders"][1]
        self.assertEqual("INPUT_GAPS", row["status"])
        self.assertIn("未来盘前税款收退", row["detail"])

    def test_pretrade_reserves_both_unpaid_taxes_together_without_erasing_order(self):
        self.evidence["execution"]["portfolio_ledger"]["initial_cash_cny"] = 1440.75
        for source in self.payload["arms"].values():
            source["dividend_receipts"][0].update(tax_withheld_cny=10, net_cny=90)
            for key in ("bonus_tax_debits", "bonus_tax_revisions", "bonus_tax_refunds"):
                source[key] = []
        self.second_buy()
        arm = self.arm()
        row = arm["pretrade_review"]["orders"][1]
        self.assertEqual("BREACHES_FOUND", row["status"])
        self.assertEqual(20, row["stress_cash_after_cny"])
        self.assertEqual(10, row["dividend_tax_cash_reserve_cny"])
        self.assertEqual(20, row["bonus_tax_cash_reserve_cny"])
        self.assertIn("INSUFFICIENT_CASH_AFTER_BONUS_TAX_RESERVE", row["breaches"])
        self.assertEqual(2, len(arm["transactions"]))

    def test_mixed_same_instant_cash_cannot_be_resolved_by_category_order(self):
        for source in self.payload["arms"].values():
            source["bonus_tax_refunds"][0].update(posted_at_utc=self.dates[4] + "T08:00:00Z", known_at_utc=self.dates[4] + "T08:01:00Z", date=self.dates[4])
        # Even an impossible revision/refund source must fail before any mixed P&L.
        arm = self.arm()
        self.assertEqual([], arm["daily"])
        self.assertIsNone(arm["risk"])

    def test_same_instant_helper_has_no_type_sort_escape(self):
        rows = [(self.dates[5] + "T00:30:00Z", "TAX_ASSESSMENT", "DIV-1", {}),
                (self.dates[5] + "T00:30:00Z", "BONUS_TAX_REVISION", "BONUS-1", {})]
        with self.assertRaisesRegex(ValueError, "混合事项同秒"):
            mixed.ordered(rows, self.source())

    def test_multiple_bonus_components_in_one_plan_remain_explicitly_unsupported(self):
        corporate = copy.deepcopy(self.payload["corporate_actions"])
        corporate["corporate_action_groups"][0]["components"].append({"event_id": "CAP-1", "role": "CAPITALIZATION_SHARES", "component_source_id": "SOURCE-CAP-1"})
        with self.assertRaisesRegex(ValueError, "最多一个"):
            mixed.guard({"timeline": "DECLARED_CONTRACTS_CHECKED_ONLY", "registration": "REGISTERED_LOTS_RECONCILED_ONLY"}, corporate)

    def test_unknown_bonus_tax_remains_unknown_instead_of_becoming_exempt(self):
        for source in self.payload["arms"].values():
            for key in ("bonus_tax_assessments", "bonus_tax_revisions", "bonus_tax_refunds"):
                source[key] = []
        arm = self.arm()
        self.assertEqual("BONUS_TAX_UNRESOLVED", arm["status"])
        self.assertIsNone(arm["daily"][4]["nav_cny"])
        self.assertEqual(9054.5, arm["daily"][4]["cash_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])


class RegisteredMixedCorporateTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        windows_fixture.configure(self.fixture)
        self.fixture.documents["execution"]["portfolio_ledger"]["corporate_action_policy"] = mixed.POLICY
        self.fixture.documents["execution"][timeline.KEY] = timeline_fixture.policy()
        self.fixture.documents["execution"][registration.KEY] = registration_fixture.policy()
        self.fixture.save_document("execution")

    def inputs(self, spec, evidence):
        inputs = windows_fixture.payload(spec, evidence)
        for payload in inputs["scope_inputs"].values():
            timeline_fixture.attach(payload)
        return inputs

    def test_all_windows_freeze_mixed_accounting_without_adoption(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs, output = self.inputs(spec, evidence), self.fixture.root / "runs"
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        for scope in report["scopes"].values():
            self.assertEqual("COMPLETE_DESCRIPTIVE_ONLY", scope["report"]["arms"]["A_BASELINE"]["status"])
            self.assertTrue(scope["report"]["arms"]["A_BASELINE"]["mixed_corporate_book"]["cash_and_tax_replayed"])
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        self.assertIn("research_mixed_corporate.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_switch_mixed_policy_after_viewing(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        timeline_fixture.bonus_fixture.enable(self.fixture.documents)
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = self.inputs(spec, evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
