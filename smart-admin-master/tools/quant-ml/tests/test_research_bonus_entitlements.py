"""Synthetic bonus rights: no tax assumptions, theoretical fills, or authenticated sources."""

import copy
import sys
import unittest
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_bonus_entitlements as bonus
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_source_audit as source_audit
import test_research_portfolio as fixture
import test_research_protocol as protocol_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_share_reorganizations as share_fixture
import test_research_source_audit as audit_fixture


def enable(evidence):
    evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = bonus.POLICY


def attach(payload, credit_index=2):
    dates = sorted({row["date"] for row in payload["market"]["rows"]})
    identity = payload["corporate_actions"]["coverage"]["security_ids"][0]
    for row in payload["market"]["rows"]:
        price = 10 if row["date"] < dates[2] else 5
        row.update(open=price, high=price * 1.2, low=price * .8, close=price)
    payload["corporate_actions"]["events"] = [{"event_id": "BONUS-1", "type": "BONUS_SHARES", "security_id": identity,
        "record_date": dates[1], "ex_date": dates[2], "credit_date": dates[credit_index],
        "bonus_numerator": 1, "bonus_denominator": 1, "recognition_at_utc": dates[2] + "T00:10:00Z",
        "terms_known_at_utc": dates[1] + "T00:00:00Z", "source_reference": "SYNTHETIC_BONUS_TERMS"}]
    for source in payload["arms"].values():
        source["orders"] = source["orders"][:1]
        source["orders"][0]["executed_at_utc"] = dates[1] + "T01:30:00Z"
        source["bonus_records_complete"] = True
        source["bonus_share_receipts"] = [{"receipt_id": "BONUS-RECEIPT-1", "event_id": "BONUS-1",
            "credited_at_utc": dates[credit_index] + "T00:30:00Z", "receipt_known_at_utc": dates[credit_index] + "T00:40:00Z",
            "tradable_from_date": dates[credit_index], "cash_effect_cny": 0,
            "lot_allocations": [{"parent_lot_id": "BUY-1", "eligible_quantity": 100, "bonus_quantity": 100}],
            "source_reference": "SYNTHETIC_CREDIT"}]
        source["bonus_tax_assessments"] = [{"event_id": "BONUS-1", "eligible_quantity": 100, "final_tax_cny": 0,
            "known_at_utc": dates[1] + "T08:00:00Z", "source_reference": "SYNTHETIC_ACCOUNT_FINAL_TAX"}]
    reseal(payload)


def reseal(payload):
    fixture.reseal(payload)
    for source in payload["arms"].values():
        for key in ("bonus_share_receipts", "bonus_tax_assessments"):
            source[key + "_sha256"] = portfolio.digest(source[key])
        if "pretrade_snapshots" in source:
            source["pretrade_snapshots_sha256"] = portfolio.digest(source["pretrade_snapshots"])


class ResearchBonusEntitlementsTest(unittest.TestCase):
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

    def event(self):
        return self.payload["corporate_actions"]["events"][0]

    def receipt(self):
        return self.source()["bonus_share_receipts"][0]

    def arm(self):
        reseal(self.payload)
        return portfolio.generate(self.spec, self.evidence, self.payload)["arms"]["A_BASELINE"]

    def sell(self, index, lot="BUY-1", quantity=100):
        notional = Decimal(5 * quantity)
        self.source()["orders"].append({"order_id": "SELL-" + str(len(self.source()["orders"])), "sequence": len(self.source()["orders"]) + 1,
            "security_id": 1, "observation_date": self.dates[0], "date": self.dates[index], "side": "SELL",
            "quantity": quantity, "price": 5, "execution_allowed": True, "complete_order": True,
            "fees_cny": {"commission": float(portfolio.money(max(notional / 1000, Decimal(5)))), "sell_tax": float(notional / 1000)},
            "additional_slippage_cny": float(notional / 2000), "allocations": [{"buy_order_id": lot, "quantity": quantity}],
            "executed_at_utc": self.dates[index] + "T01:30:00Z"})

    def test_bonus_and_capitalization_preserve_cash_original_lot_and_raw_prices(self):
        for action_type in bonus.TYPES:
            with self.subTest(type=action_type):
                self.event()["type"] = action_type
                reseal(self.payload)
                before = copy.deepcopy(self.payload)
                arm = self.arm()
                self.assertEqual(200, sum(row["remaining"] for row in arm["ending_lots"]))
                self.assertEqual(100, arm["ending_lots"][0]["remaining"])
                self.assertEqual("BUY-1", arm["ending_lots"][1]["parent_lot_id"])
                self.assertEqual(8994.5, arm["daily"][2]["cash_cny"])
                self.assertEqual(9994.5, arm["daily"][2]["nav_cny"])
                self.assertAlmostEqual(-.055, arm["risk"]["total_return_pct"])
                self.assertEqual(0, arm["net_external_flow_cny"])
                self.assertEqual(before, self.payload)
                self.assertFalse(arm["bonus_share_book"]["eligible_for_adoption"])

    def test_pending_rights_are_not_spendable_shares_or_imputed_nav_and_history_stays_unknown(self):
        attach(self.payload, 4)
        arm = self.arm()
        row = arm["daily"][2]
        self.assertEqual(100, row["positions"][0]["quantity"])
        self.assertEqual(100, row["bonus_entitlements"]["pending_entitlements"][0]["bonus_quantity"])
        self.assertIsNone(row["nav_cny"])
        self.assertIsNone(row["bonus_entitlements"]["pending_entitlements"][0]["valuation_cny"])
        self.assertEqual(9994.5, arm["daily"][4]["nav_cny"])
        self.assertIsNone(arm["daily"][4]["performance_nav_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])
        self.assertEqual("BONUS_VALUATION_HISTORY_INCOMPLETE", arm["status"])
        self.assertEqual(2, len(arm["bonus_share_book"]["valuation_gap_history"]))

    def test_real_post_credit_price_change_and_missing_mark_are_not_hidden(self):
        for row in self.payload["market"]["rows"][2:]:
            row.update(open=6, high=7, low=4, close=6)
        arm = self.arm()
        self.assertEqual(10194.5, arm["daily"][2]["nav_cny"])
        self.assertAlmostEqual(1.945, arm["risk"]["total_return_pct"])
        del self.payload["market"]["rows"][2]
        arm = self.arm()
        self.assertEqual(200, arm["daily"][2]["positions"][0]["quantity"])
        self.assertIsNone(arm["daily"][2]["nav_cny"])
        self.assertIsNone(arm["risk"]["total_return_pct"])

    def test_record_day_remaining_shares_are_frozen_after_actual_partial_sale(self):
        event = self.event()
        event.update(record_date=self.dates[2], ex_date=self.dates[3], credit_date=self.dates[3],
                     recognition_at_utc=self.dates[3] + "T00:10:00Z")
        for row in self.payload["market"]["rows"]:
            price = 10 if row["date"] < self.dates[3] else 5
            row.update(open=price, high=price * 1.2, low=price * .8, close=price)
        for source in self.payload["arms"].values():
            source["bonus_share_receipts"][0].update(credited_at_utc=self.dates[3] + "T00:30:00Z",
                receipt_known_at_utc=self.dates[3] + "T00:40:00Z", tradable_from_date=self.dates[3])
            source["bonus_share_receipts"][0]["lot_allocations"][0].update(eligible_quantity=60, bonus_quantity=60)
            source["bonus_tax_assessments"][0]["eligible_quantity"] = 60
            source["orders"].append({"order_id": "RECORD-SELL", "sequence": 2, "security_id": 1,
                "observation_date": self.dates[0], "date": self.dates[2], "side": "SELL", "quantity": 40,
                "price": 10, "execution_allowed": True, "complete_order": True,
                "fees_cny": {"commission": 5, "sell_tax": .4}, "additional_slippage_cny": .2,
                "allocations": [{"buy_order_id": "BUY-1", "quantity": 40}], "executed_at_utc": self.dates[2] + "T02:00:00Z"})
        arm = self.arm()
        self.assertEqual(60, arm["bonus_share_book"]["accruals"][0]["eligible_quantity"])
        self.assertEqual(120, sum(row["remaining"] for row in arm["ending_lots"]))
        self.assertEqual(9988.9, arm["daily"][-1]["nav_cny"])

    def test_account_total_integral_does_not_allow_fractional_original_lots(self):
        self.event()["bonus_denominator"] = 4
        for source in self.payload["arms"].values():
            first = source["orders"][0]
            first.update(quantity=50, additional_slippage_cny=.25)
            source["orders"].append(dict(first, order_id="BUY-2", sequence=2))
        with self.assertRaisesRegex(ValueError, "碎股"):
            self.arm()

    def test_overlapping_bonus_windows_and_boolean_ratios_are_rejected(self):
        second = dict(self.event(), event_id="BONUS-2", type="CAPITALIZATION_SHARES")
        self.payload["corporate_actions"]["events"].append(second)
        with self.assertRaisesRegex(ValueError, "重叠"):
            self.arm()
        self.payload["corporate_actions"]["events"].pop()
        self.event()["bonus_numerator"] = True
        with self.assertRaisesRegex(ValueError, "正整数"):
            self.arm()

    def test_original_sold_after_record_does_not_cancel_pending_bonus(self):
        attach(self.payload, 4)
        self.sell(2)
        arm = self.arm()
        self.assertEqual(1, len(arm["ending_lots"]))
        self.assertEqual("BONUS:BONUS-1:BUY-1", arm["ending_lots"][0]["buy_order_id"])
        self.assertEqual(100, arm["ending_lots"][0]["remaining"])
        self.assertEqual(9488.75, arm["daily"][4]["cash_cny"])

    def test_original_shares_remain_sellable_while_new_shares_are_locked(self):
        self.receipt()["tradable_from_date"] = self.dates[4]
        self.sell(2)
        arm = self.arm()
        self.assertEqual(100, arm["daily"][2]["positions"][0]["quantity"])
        self.assertEqual(0, arm["daily"][2]["positions"][0]["tradable_quantity"])
        self.assertEqual(100, arm["daily"][4]["positions"][0]["tradable_quantity"])
        self.sell(3, "BONUS:BONUS-1:BUY-1")
        with self.assertRaisesRegex(ValueError, "可卖"):
            self.arm()
        self.source()["orders"][-1]["date"] = self.dates[4]
        self.source()["orders"][-1]["executed_at_utc"] = self.dates[4] + "T01:30:00Z"
        self.assertEqual([], self.arm()["ending_lots"])

    def test_pending_cannot_be_sold_or_allocated_to_original_lot(self):
        attach(self.payload, 4)
        self.sell(2, "BONUS:BONUS-1:BUY-1")
        with self.assertRaisesRegex(ValueError, "未知"):
            self.arm()
        self.source()["orders"].pop()
        self.sell(2, quantity=200)
        with self.assertRaisesRegex(ValueError, "超卖"):
            self.arm()

    def test_missing_late_and_nonzero_tax_are_not_assumed_exempt(self):
        tax = self.source()["bonus_tax_assessments"][0]
        tax["known_at_utc"] = self.dates[3] + "T00:00:00Z"
        self.assertEqual("BONUS_NET_ASSETS_UNRESOLVED", self.arm()["status"])
        self.source()["bonus_tax_assessments"] = []
        self.assertIsNone(self.arm()["daily"][-1]["nav_cny"])
        self.source()["bonus_tax_assessments"] = [dict(tax, final_tax_cny=10)]
        with self.assertRaisesRegex(ValueError, "最终零税"):
            self.arm()

    def test_missing_receipt_and_unobserved_future_credit_are_distinct(self):
        self.source()["bonus_share_receipts"] = []
        with self.assertRaisesRegex(ValueError, "到期"):
            self.arm()
        calendar = self.evidence["calendar"]["sessions"]
        self.event()["credit_date"] = calendar[calendar.index(self.dates[-1]) + 1]
        for source in self.payload["arms"].values():
            source["bonus_share_receipts"] = []
        arm = self.arm()
        self.assertEqual("BONUS_NET_ASSETS_UNRESOLVED", arm["status"])
        self.assertEqual(100, arm["bonus_share_book"]["ending_pending_entitlements"][0]["bonus_quantity"])

    def test_fractional_and_incorrect_lot_allocations_fail_without_rounding(self):
        self.event()["bonus_denominator"] = 3
        with self.assertRaisesRegex(ValueError, "碎股"):
            self.arm()
        self.event()["bonus_denominator"] = 1
        for field, value in (("eligible_quantity", 99), ("bonus_quantity", 99), ("parent_lot_id", "OTHER")):
            row = self.receipt()["lot_allocations"][0]
            previous = row[field]
            row[field] = value
            with self.assertRaises(ValueError):
                self.arm()
            row[field] = previous

    def test_zero_registered_holdings_cannot_receive_other_account_bonus(self):
        source = self.source()
        source["orders"] = []
        source["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_NOT_SELECTED")
        source["bonus_tax_assessments"] = []
        with self.assertRaisesRegex(ValueError, "零登记"):
            self.arm()
        source["bonus_share_receipts"] = []
        arm = self.arm()
        self.assertEqual(0, arm["risk"]["total_return_pct"])
        self.assertEqual([], arm["bonus_share_book"]["accruals"])

    def test_early_future_and_wrong_business_date_receipts_are_rejected(self):
        receipt = self.receipt()
        valid = copy.deepcopy(receipt)
        for key, value in (("credited_at_utc", self.dates[1] + "T08:00:00Z"),
                           ("receipt_known_at_utc", self.dates[2] + "T02:00:00Z"),
                           ("tradable_from_date", self.dates[1]), ("cash_effect_cny", 1)):
            receipt[key] = value
            with self.assertRaises(ValueError):
                self.arm()
            receipt.update(valid)
        self.source()["orders"][0]["executed_at_utc"] = self.dates[1] + "T00:00:00Z"
        with self.assertRaisesRegex(ValueError, "日初切片"):
            self.arm()

    def test_duplicate_future_terms_tax_quantity_and_namespace_conflict_fail(self):
        self.event()["terms_known_at_utc"] = self.dates[2] + "T00:00:00Z"
        with self.assertRaisesRegex(ValueError, "登记收盘前"):
            self.arm()
        self.event()["terms_known_at_utc"] = self.dates[1] + "T00:00:00Z"
        self.source()["bonus_tax_assessments"][0]["eligible_quantity"] = 99
        with self.assertRaisesRegex(ValueError, "税务"):
            self.arm()
        self.source()["bonus_tax_assessments"][0]["eligible_quantity"] = 100
        self.source()["bonus_share_receipts"].append(copy.deepcopy(self.receipt()))
        with self.assertRaisesRegex(ValueError, "重复"):
            self.arm()
        self.source()["bonus_share_receipts"].pop()
        # A future declared order ID may not collide with a derived lot ID.
        self.sell(4)
        self.source()["orders"][-1]["order_id"] = "BONUS:BONUS-1:BUY-1"
        with self.assertRaisesRegex(ValueError, "身份冲突"):
            self.arm()

    def test_old_policy_mixed_actions_and_missing_completeness_remain_blocked(self):
        self.source()["bonus_records_complete"] = False
        self.assertIn("BONUS_RECORDS_INCOMPLETE", self.arm()["blocking_reasons"])
        self.source()["bonus_records_complete"] = True
        self.evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = "REJECT_ACTION_WINDOWS"
        self.assertIn("CORPORATE_ACTION_WINDOW_UNSUPPORTED", self.arm()["blocking_reasons"])
        enable(self.evidence)
        self.payload["corporate_actions"]["events"].append({"type": "CASH_DIVIDEND"})
        self.assertIn("CORPORATE_ACTION_WINDOW_UNSUPPORTED", self.arm()["blocking_reasons"])

    def test_hash_and_source_publication_include_credit_and_tax_clocks(self):
        self.source()["bonus_share_receipts_sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "checksum"):
            portfolio.generate(self.spec, self.evidence, self.payload)
        self.source()["bonus_tax_assessments"][0]["known_at_utc"] = self.dates[-1] + "T07:01:00Z"
        reseal(self.payload)
        self.evidence["execution"]["portfolio_source_audit"] = audit_fixture.policy()
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        review = source_audit.audit(self.spec, self.evidence, self.payload, self.dates)
        self.assertIn("DECLARED_TIME_INVALID", {row["code"] for row in review["components"]["arms.A_BASELINE"]["issues"]})

    def add_second_buy(self):
        # Reuse only the existing frozen second-opportunity helper, then reseal bonus data.
        helper = share_fixture.ResearchShareReorganizationsTest()
        helper.evidence, helper.payload, helper.dates = self.evidence, self.payload, self.dates
        helper.add_second_buy()
        for source in self.payload["arms"].values():
            source["orders"][1]["decision_limit_price"] = 5
            source["pretrade_snapshots"][1]["marks"][0]["price"] = 5

    def test_pretrade_replays_bonus_credit_and_ex_date_volume_units(self):
        self.add_second_buy()
        arm = self.arm()
        row = arm["pretrade_review"]["orders"][1]
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", row["status"])
        self.assertEqual(2000, row["reference_volume_shares"])
        self.assertEqual(5, row["reference_participation_pct"])
        self.assertEqual(300, sum(lot["remaining"] for lot in arm["ending_lots"]))
        snapshot = self.source()["pretrade_snapshots"][1]
        snapshot["as_of_utc"] = self.dates[2] + "T00:20:00Z"
        self.source()["orders"][1]["submitted_at_utc"] = self.dates[2] + "T00:21:00Z"
        self.assertEqual("INPUT_GAPS", self.arm()["pretrade_review"]["orders"][1]["status"])

    def test_pretrade_pending_and_unknown_tax_do_not_invent_assets(self):
        attach(self.payload, 4)
        self.add_second_buy()
        self.assertEqual("INPUT_GAPS", self.arm()["pretrade_review"]["orders"][1]["status"])
        self.assertIn("送转权益", self.arm()["pretrade_review"]["orders"][1]["detail"])


class RegisteredBonusEntitlementsTest(unittest.TestCase):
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

    def test_all_windows_are_sealed_idempotent_and_never_adopted(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs, output = self.inputs(spec, evidence), self.fixture.root / "runs"
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        self.assertEqual(5, len(report["scopes"]))
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        self.assertIn("research_bonus_entitlements.py", pipeline.implementation_identity())

    def test_policy_cannot_change_after_seeing_the_same_holdout(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_ledger"]["corporate_action_policy"] = "REJECT_ACTION_WINDOWS"
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = self.inputs(spec, evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
