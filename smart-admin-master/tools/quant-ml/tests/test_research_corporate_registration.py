"""Common register reconciliation from synthetic receipts, without cash or recommendation claims."""

import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_corporate_registration as registration
import research_corporate_timeline as timeline
import research_pipeline as pipeline
import research_portfolio as portfolio
import test_research_corporate_timeline as timeline_fixture
import test_research_portfolio as fixture
import test_research_portfolio_validation as windows_fixture
import test_research_protocol as protocol_fixture


def policy():
    return {"schema_version": "hengce.quant.corporate-registration-policy.v1", "mode": "REPLAY_DECLARED_SHARE_RECEIPTS_ONLY",
            "initial_positions": "EMPTY", "group_scope": "CASH_DIVIDEND_AND_INTEGER_BONUS", "max_orders": 20000, "max_lots": 20000}


class CorporateRegistrationTest(unittest.TestCase):
    def setUp(self):
        self.base = timeline_fixture.CorporateTimelineTest()
        self.base.setUp()
        self.addCleanup(self.base.doCleanups)
        self.spec, self.evidence, self.payload, self.dates = self.base.spec, self.base.evidence, self.base.payload, self.base.dates
        self.evidence["execution"][registration.KEY] = policy()
        self.base.fixture.save_document("execution")
        # Saving the policy changes the frozen execution binding.
        for source in self.payload["arms"].values():
            source["protocol_sha256"] = portfolio.digest(self.spec)
            source["execution_rules_sha256"] = self.spec["evidence"]["execution"]["sha256"]
        self.observations = [row for row in self.evidence["observations"]["rows"] if row["partition"] == "final_holdout"]

    def source(self):
        return self.payload["arms"]["A_BASELINE"]

    def audit(self):
        timeline_fixture.reseal(self.payload)
        clock = timeline.audit(self.evidence, self.payload, self.dates, self.evidence["calendar"]["sessions"], [1])
        return registration.audit(self.spec, self.evidence, self.payload, self.dates, self.evidence["calendar"]["sessions"], self.observations, clock)

    def arm(self):
        return self.audit()["arms"]["A_BASELINE"]

    def sell(self, index, quantity=100, lot_id="BUY-1", order_id="SELL-1"):
        row = dict(self.source()["orders"][0], order_id=order_id, sequence=2, side="SELL", date=self.dates[index],
                   quantity=quantity, executed_at_utc=self.dates[index] + "T01:30:00Z",
                   allocations=[{"buy_order_id": lot_id, "quantity": quantity}])
        self.source()["orders"].append(row)
        return row

    def two_buys(self):
        source = self.source()
        first = source["orders"][0]
        first["quantity"] = 40
        source["orders"].append(dict(first, order_id="BUY-2", quantity=60, sequence=2, executed_at_utc=self.dates[1] + "T02:00:00Z"))
        source["bonus_share_receipts"][0]["lot_allocations"] = [
            {"parent_lot_id": "BUY-1", "eligible_quantity": 40, "bonus_quantity": 40},
            {"parent_lot_id": "BUY-2", "eligible_quantity": 60, "bonus_quantity": 60}]

    def second_cash_group(self, record_index, quantity):
        event = copy.deepcopy(self.payload["corporate_actions"]["events"][-1])
        record, ex, pay = self.dates[record_index], self.dates[record_index + 1], self.dates[record_index + 2]
        event.update(event_id="DIV-2", record_date=record, ex_date=ex, pay_date=pay, recognition_at_utc=ex + "T00:12:00Z")
        self.payload["corporate_actions"]["events"].append(event)
        self.payload["corporate_actions"]["corporate_action_groups"].append({"group_id": "GROUP-2", "security_id": 1,
            "record_date": record, "ex_date": ex, "known_at_utc": record + "T00:00:00Z", "source_reference": "SYNTHETIC_SECOND_PLAN",
            "components": [{"event_id": "DIV-2", "role": "CASH_DIVIDEND", "component_source_id": "SOURCE-DIV-2"}]})
        for source in self.payload["arms"].values():
            source["corporate_action_entitlements"].append(dict(source["corporate_action_entitlements"][0], group_id="GROUP-2",
                record_date=record, eligible_quantity=quantity, known_at_utc=record + "T07:30:00Z"))
            source["dividend_tax_assessments"].append(dict(source["dividend_tax_assessments"][0], event_id="DIV-2",
                eligible_quantity=quantity, known_at_utc=record + "T08:05:00Z"))
            source["dividend_receipts"].append(dict(source["dividend_receipts"][0], receipt_id="DIV-RECEIPT-2", event_id="DIV-2",
                date=pay, posted_at_utc=pay + "T09:00:00Z", gross_cny=quantity, net_cny=quantity - 20))
            source["corporate_action_receipt_visibility"].append(dict(source["corporate_action_receipt_visibility"][0],
                record_id="DIV-RECEIPT-2", known_at_utc=pay + "T09:01:00Z"))

    def test_actual_registered_lots_and_bonus_credits_are_reconciled_without_mixed_pnl(self):
        before = copy.deepcopy(self.payload)
        report = self.audit()
        self.assertEqual("REGISTERED_LOTS_RECONCILED_ONLY", report["status"])
        self.assertTrue(report["registered_lot_replay"])
        self.assertFalse(report["mixed_execution_supported"])
        self.assertFalse(report["cash_and_tax_replayed"])
        self.assertFalse(report["buy_allowed"])
        arm = report["arms"]["A_BASELINE"]
        self.assertEqual(100, arm["groups"]["GROUP-1"]["lots"]["BUY-1"]["remaining"])
        self.assertEqual({"1": 200}, arm["closing_quantities"])
        self.assertEqual([], arm["pending_claims"])
        self.assertEqual(before, self.payload)
        result = portfolio.generate(self.spec, self.evidence, self.payload)
        self.assertEqual("INCOMPLETE", result["arms"]["A_BASELINE"]["status"])
        self.assertIsNone(result["arms"]["A_BASELINE"]["risk"])

    def test_common_declared_total_does_not_replace_actual_registration(self):
        self.source()["orders"][0]["quantity"] = 200
        report = self.arm()
        self.assertFalse(report["registered_lot_replay"])
        self.assertIn("收盘实际余股", report["issues"][0]["detail"])

    def test_same_total_but_wrong_parent_lot_is_not_accepted(self):
        self.source()["bonus_share_receipts"][0]["lot_allocations"][0]["parent_lot_id"] = "OTHER"
        self.assertIn("实际登记全部批次", self.arm()["issues"][0]["detail"])

    def test_component_allocations_must_match_each_actual_lot_not_only_the_total(self):
        self.two_buys()
        self.assertEqual("REGISTERED_LOTS_RECONCILED_ONLY", self.arm()["status"])
        for row in self.source()["bonus_share_receipts"][0]["lot_allocations"]:
            row.update(eligible_quantity=50, bonus_quantity=50)
        self.assertIn("逐批次分配", self.arm()["issues"][0]["detail"])

    def test_record_close_counts_partial_sale_before_registration(self):
        for event in self.payload["corporate_actions"]["events"]:
            event.update(record_date=self.dates[2], ex_date=self.dates[3], recognition_at_utc=self.dates[3] + ("T00:10:00Z" if event["type"] != "CASH_DIVIDEND" else "T00:11:00Z"))
        group = self.payload["corporate_actions"]["corporate_action_groups"][0]
        group.update(record_date=self.dates[2], ex_date=self.dates[3])
        for source in self.payload["arms"].values():
            source["corporate_action_entitlements"][0].update(record_date=self.dates[2], known_at_utc=self.dates[2] + "T07:30:00Z")
            source["bonus_entitlement_marks"] = [row for row in source["bonus_entitlement_marks"] if row["date"] >= self.dates[3]]
        self.sell(2, 40)
        self.assertIn("收盘实际余股", self.arm()["issues"][0]["detail"])
        source = self.source()
        source["corporate_action_entitlements"][0]["eligible_quantity"] = 60
        source["dividend_tax_assessments"][0]["eligible_quantity"] = 60
        source["dividend_receipts"][0].update(gross_cny=60, net_cny=40)
        source["bonus_tax_assessments"][0]["eligible_quantity"] = 60
        source["bonus_share_receipts"][0]["lot_allocations"][0].update(eligible_quantity=60, bonus_quantity=60)
        source["bonus_entitlement_marks"][0]["bonus_quantity"] = 60
        arm = self.arm()
        self.assertEqual("REGISTERED_LOTS_RECONCILED_ONLY", arm["status"])
        self.assertEqual(60, arm["groups"]["GROUP-1"]["eligible_quantity"])
        self.assertEqual({"1": 120}, arm["closing_quantities"])

    def test_original_shares_sold_after_record_do_not_erase_bonus_entitlement(self):
        self.sell(3)
        arm = self.arm()
        self.assertEqual("REGISTERED_LOTS_RECONCILED_ONLY", arm["status"])
        self.assertEqual(0, arm["closing_lots"]["BUY-1"]["remaining"])
        self.assertEqual(100, arm["closing_lots"]["BONUS:BONUS-1:BUY-1"]["remaining"])

    def test_uncredited_bonus_cannot_be_sold(self):
        self.sell(3, lot_id="BONUS:BONUS-1:BUY-1")
        self.assertIn("未知批次", self.arm()["issues"][0]["detail"])

    def test_credit_does_not_override_listing_lock(self):
        self.source()["bonus_share_receipts"][0]["tradable_from_date"] = self.dates[6]
        self.sell(5, lot_id="BONUS:BONUS-1:BUY-1")
        self.assertIn("未到可卖日", self.arm()["issues"][0]["detail"])

    def test_credited_bonus_can_be_sold_when_explicitly_tradable(self):
        self.sell(4, lot_id="BONUS:BONUS-1:BUY-1")
        arm = self.arm()
        self.assertEqual("REGISTERED_LOTS_RECONCILED_ONLY", arm["status"])
        self.assertEqual({"1": 100}, arm["closing_quantities"])

    def test_sell_requires_valid_allocations_and_never_guesses_fifo(self):
        row = self.sell(3)
        for allocations in (None, [], [{"buy_order_id": "BUY-1", "quantity": 101}],
                            [{"buy_order_id": "BUY-1", "quantity": 50}] * 2,
                            [{"buy_order_id": "BUY-1", "quantity": 90}]):
            row["allocations"] = allocations
            self.assertEqual("REGISTRATION_REPLAY_GAPS", self.arm()["status"])

    def test_same_day_sale_cannot_create_registration_space(self):
        self.sell(1)
        self.assertIn("同日卖出", self.arm()["issues"][0]["detail"])

    def test_non_frozen_and_incomplete_orders_are_not_registration_evidence(self):
        first = self.source()["orders"][0]
        for key, value in (("observation_date", self.dates[1]), ("complete_order", False), ("execution_allowed", False)):
            original = first[key]
            first[key] = value
            self.assertEqual("REGISTRATION_REPLAY_GAPS", self.arm()["status"])
            first[key] = original
        self.source()["execution_complete"] = False
        self.assertIn("完整且绑定", self.arm()["issues"][0]["detail"])

    def test_bonus_lot_cannot_collide_with_any_order_identity(self):
        self.sell(5, order_id="BONUS:BONUS-1:BUY-1")
        self.assertIn("身份冲突", self.arm()["issues"][0]["detail"])

    def test_sequential_group_register_includes_previously_credited_bonus(self):
        self.second_cash_group(5, 200)
        arm = self.arm()
        self.assertEqual("REGISTERED_LOTS_RECONCILED_ONLY", arm["status"])
        self.assertEqual(100, arm["groups"]["GROUP-1"]["eligible_quantity"])
        self.assertEqual(200, arm["groups"]["GROUP-2"]["eligible_quantity"])
        self.assertEqual(2, len(arm["groups"]["GROUP-2"]["lots"]))

    def test_pending_group_cannot_be_re_registered_through_overlapping_plan(self):
        self.second_cash_group(3, 100)
        report = self.audit()
        self.assertEqual("REGISTRATION_REPLAY_GAPS", report["status"])
        self.assertIn("区间重叠", report["issues"][0]["detail"])

    def test_whole_account_integer_does_not_hide_fractional_actual_lots(self):
        self.two_buys()
        self.payload["corporate_actions"]["events"][0]["bonus_denominator"] = 100
        self.source()["bonus_share_receipts"][0]["lot_allocations"] = [{"parent_lot_id": "BUY-1", "eligible_quantity": 100, "bonus_quantity": 1}]
        for source in self.payload["arms"].values():
            for mark in source["bonus_entitlement_marks"]:
                mark["bonus_quantity"] = 1
            source["bonus_share_receipts"][0]["lot_allocations"] = [{"parent_lot_id": "BUY-1", "eligible_quantity": 100, "bonus_quantity": 1}]
        self.assertIn("逐批次存在碎股", self.arm()["issues"][0]["detail"])

    def test_policy_and_work_budgets_never_silently_truncate(self):
        self.evidence["execution"][registration.KEY]["max_lots"] = 1
        self.assertIn("冻结预算", self.arm()["issues"][0]["detail"])
        self.evidence["execution"][registration.KEY]["max_lots"] = 20000
        self.two_buys()
        self.evidence["execution"][registration.KEY]["max_orders"] = 1
        self.assertIn("订单预算", self.arm()["issues"][0]["detail"])
        self.evidence["execution"][registration.KEY]["max_orders"] = True
        with self.assertRaises(ValueError):
            self.audit()

    def test_missing_policy_is_optional_but_missing_timeline_cannot_enable_replay(self):
        del self.evidence["execution"][registration.KEY]
        self.assertEqual("NOT_CONFIGURED", self.audit()["status"])
        self.evidence["execution"][registration.KEY] = policy()
        del self.evidence["execution"][timeline.KEY]
        self.assertIn("须预注册时序", self.audit()["issues"][0]["detail"])

    def test_timeline_gaps_cannot_be_hidden_by_matching_lots(self):
        self.source()["corporate_action_receipt_visibility"] = []
        self.assertIn("先补齐该组时序", self.arm()["issues"][0]["detail"])

    def test_explicit_zero_entitlements_do_not_create_cash_or_share_lots(self):
        for source in self.payload["arms"].values():
            source["orders"] = []
            source["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_NOT_SELECTED")
            source["corporate_action_entitlements"][0]["eligible_quantity"] = 0
            source["corporate_action_receipt_visibility"] = []
            source["dividend_tax_assessments"][0].update(eligible_quantity=0, final_tax_cny=0)
            source["bonus_tax_assessments"][0].update(eligible_quantity=0, final_tax_cny=0)
            for key in ("dividend_receipts", "bonus_share_receipts", "bonus_entitlement_marks", "bonus_tax_debits", "bonus_tax_revisions", "bonus_tax_refunds"):
                source[key] = []
        arm = self.arm()
        self.assertEqual("REGISTERED_LOTS_RECONCILED_ONLY", arm["status"])
        self.assertEqual({}, arm["closing_lots"])
        self.assertEqual(0, arm["groups"]["GROUP-1"]["eligible_quantity"])
        self.assertEqual([], arm["credits"])

    def test_credit_outside_window_stays_pending_instead_of_imputing_shares(self):
        calendar = self.evidence["calendar"]["sessions"]
        self.payload["corporate_actions"]["events"][0]["credit_date"] = calendar[calendar.index(self.dates[-1]) + 1]
        for source in self.payload["arms"].values():
            source["bonus_tax_assessments"][0]["final_tax_cny"] = 0
            for key in ("bonus_share_receipts", "bonus_entitlement_marks", "bonus_tax_debits", "bonus_tax_revisions", "bonus_tax_refunds"):
                source[key] = []
        arm = self.arm()
        self.assertEqual("REGISTERED_LOTS_RECONCILED_ONLY", arm["status"])
        self.assertEqual({"1": 100}, arm["closing_quantities"])
        self.assertEqual(100, arm["pending_claims"][0]["bonus_quantity"])
        self.assertEqual([], arm["credits"])

    def test_capitalization_uses_same_common_pre_action_lots(self):
        self.payload["corporate_actions"]["events"][0]["type"] = "CAPITALIZATION_SHARES"
        self.payload["corporate_actions"]["corporate_action_groups"][0]["components"][0]["role"] = "CAPITALIZATION_SHARES"
        self.assertEqual("REGISTERED_LOTS_RECONCILED_ONLY", self.arm()["status"])

    def test_mechanical_conversion_is_explicitly_outside_registration_scope(self):
        event = self.payload["corporate_actions"]["events"][0]
        event["type"] = "SHARE_SPLIT"
        self.payload["corporate_actions"]["corporate_action_groups"][0]["components"][0]["role"] = "SHARE_SPLIT"
        event["effective_date"] = event["ex_date"]
        report = self.audit()
        self.assertIn("不支持拆并", report["issues"][0]["detail"])
        self.assertFalse(report["registered_lot_replay"])

    def test_replay_sources_must_bind_correct_protocol_and_parameters(self):
        for key in ("protocol_sha256", "parameters_sha256", "execution_rules_sha256"):
            original = self.source()[key]
            self.source()[key] = "0" * 64
            self.assertIn("完整且绑定", self.arm()["issues"][0]["detail"])
            self.source()[key] = original
        self.source()["opportunities"][0]["status"] = "UNKNOWN"
        self.assertIn("机会遗漏/重复/未知", self.arm()["issues"][0]["detail"])

    def test_configured_registration_gap_closes_pure_account_comparisons(self):
        payload = fixture.fixture_payload(self.spec, self.evidence)
        payload["corporate_actions"].update(corporate_action_groups=[], corporate_action_groups_sha256=portfolio.digest([]))
        self.evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = "REJECT_ACTION_WINDOWS"
        self.evidence["execution"][registration.KEY]["max_lots"] = 1
        for source in payload["arms"].values():
            for key in ("corporate_action_entitlements", "corporate_action_receipt_visibility"):
                source[key], source[key + "_sha256"] = [], portfolio.digest([])
            first, sell = source["orders"]
            first.update(quantity=40, additional_slippage_cny=.2, executed_at_utc=first["date"] + "T01:30:00Z")
            second = dict(first, order_id="BUY-2", sequence=2, quantity=60, additional_slippage_cny=.3, executed_at_utc=first["date"] + "T02:00:00Z")
            sell.update(sequence=3, executed_at_utc=sell["date"] + "T01:30:00Z",
                        allocations=[{"buy_order_id": "BUY-1", "quantity": 40}, {"buy_order_id": "BUY-2", "quantity": 60}])
            source["orders"] = [first, second, sell]
        fixture.reseal(payload)
        report = portfolio.generate(self.spec, self.evidence, payload)
        arm = report["arms"]["A_BASELINE"]
        self.assertEqual("REGISTRATION_REPLAY_GAPS", arm["status"])
        self.assertIsNotNone(arm["accounting_risk_before_registration"]["total_return_pct"])
        self.assertIsNone(arm["risk"]["total_return_pct"])
        self.assertIsNone(report["comparisons"]["B_CALIBRATION_EV"]["net_return_delta_pp"])


class RegisteredCorporateRegistrationTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        windows_fixture.configure(self.fixture)
        timeline_fixture.bonus_fixture.enable(self.fixture.documents)
        self.fixture.documents["execution"][timeline.KEY] = timeline_fixture.policy()
        self.fixture.documents["execution"][registration.KEY] = policy()
        self.fixture.save_document("execution")

    def inputs(self, spec, evidence):
        inputs = windows_fixture.payload(spec, evidence)
        for payload in inputs["scope_inputs"].values():
            timeline_fixture.attach(payload)
        return inputs

    def test_all_windows_freeze_registration_replay_without_adoption(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs, output = self.inputs(spec, evidence), self.fixture.root / "runs"
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        for scope in report["scopes"].values():
            self.assertEqual("REGISTERED_LOTS_RECONCILED_ONLY", scope["report"]["corporate_action_registration"]["status"])
            self.assertIsNone(scope["report"]["arms"]["A_BASELINE"]["risk"])
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        self.assertIn("research_corporate_registration.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_remove_registered_lot_checks_after_viewing(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        del self.fixture.documents["execution"][registration.KEY]
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = self.inputs(spec, evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
