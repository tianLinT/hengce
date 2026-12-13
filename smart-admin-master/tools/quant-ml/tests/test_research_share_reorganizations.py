"""Synthetic exact share conversions. No price fills, tax treatment, or actual performance inferred."""

import copy
import sys
import unittest
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_share_reorganizations as shares
import research_source_audit as source_audit
import test_research_cash_flows as flow_fixture
import test_research_portfolio as portfolio_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_pretrade_risk as pretrade_fixture
import test_research_protocol as protocol_fixture
import test_research_source_audit as audit_fixture


def enable(evidence):
    evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = shares.POLICY


def attach(payload, numerator=2, denominator=1, quantity=100, tradable_index=2):
    dates = sorted({row["date"] for row in payload["market"]["rows"]})
    identity = payload["corporate_actions"]["coverage"]["security_ids"][0]
    for index, row in enumerate(payload["market"]["rows"]):
        price = 10 if index < 2 else 10 * denominator / numerator
        row.update(open=price, close=price, high=price * 1.2, low=price * .8)
    payload["corporate_actions"]["events"] = [{"event_id": "SHARE-1", "type": "SHARE_SPLIT" if numerator > denominator else "SHARE_CONSOLIDATION",
        "security_id": identity, "record_date": dates[1], "effective_date": dates[2], "ratio_numerator": numerator,
        "ratio_denominator": denominator, "terms_known_at_utc": dates[1] + "T00:00:00Z", "source_reference": "SYNTHETIC_SHARE_TERMS"}]
    for source in payload["arms"].values():
        source["orders"] = source["orders"][:1]
        notional = quantity * 10
        source["orders"][0].update(quantity=quantity, fees_cny={"commission": float(portfolio.money(max(Decimal(notional) / 1000, Decimal(5))))},
                                   additional_slippage_cny=float(portfolio.money(Decimal(notional) / 2000)),
                                   executed_at_utc=dates[1] + "T01:30:00Z")
        source["share_action_records_complete"] = True
        source["share_conversion_receipts"] = [{"receipt_id": "SHARE-RECEIPT-1", "event_id": "SHARE-1", "credited_at_utc": dates[2] + "T00:30:00Z",
            "receipt_known_at_utc": dates[2] + "T00:40:00Z",
            "tradable_from_date": dates[tradable_index], "tax_effect_cny": 0, "tax_known_at_utc": dates[1] + "T08:00:00Z", "cash_effect_cny": 0,
            "lot_conversions": [{"buy_order_id": "BUY-1", "before_quantity": quantity, "after_quantity": quantity * numerator // denominator}],
            "source_reference": "SYNTHETIC_EXACT_LOT_RECEIPT"}]
    reseal(payload)


def reseal(payload):
    portfolio_fixture.reseal(payload)
    for source in payload["arms"].values():
        if "share_conversion_receipts" in source:
            source["share_conversion_receipts_sha256"] = portfolio.digest(source["share_conversion_receipts"])


class ResearchShareReorganizationsTest(unittest.TestCase):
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

    def event(self):
        return self.payload["corporate_actions"]["events"][0]

    def generate(self):
        reseal(self.payload)
        return portfolio.generate(self.spec, self.evidence, self.payload)

    def arm(self):
        return self.generate()["arms"]["A_BASELINE"]

    def add_sell(self, index):
        for source in self.payload["arms"].values():
            converted = source["share_conversion_receipts"][0]["lot_conversions"][0]["after_quantity"]
            source["orders"].append({"order_id": "SELL-1", "sequence": 2, "security_id": 1, "observation_date": self.dates[0],
                "date": self.dates[index], "side": "SELL", "quantity": converted, "price": 1000 / converted,
                "execution_allowed": True, "complete_order": True, "fees_cny": {"commission": 5, "sell_tax": 1},
                "additional_slippage_cny": .5, "allocations": [{"buy_order_id": "BUY-1", "quantity": converted}],
                "executed_at_utc": self.dates[index] + "T01:30:00Z"})

    def test_split_preserves_cash_costs_and_value_with_explicit_raw_post_split_prices(self):
        before = copy.deepcopy(self.payload["market"]["rows"])
        arm = self.arm()
        self.assertEqual(200, arm["ending_lots"][0]["remaining"])
        self.assertEqual(8994.5, arm["daily"][-1]["cash_cny"])
        self.assertEqual(9994.5, arm["daily"][1]["nav_cny"])
        self.assertEqual(9994.5, arm["daily"][2]["nav_cny"])
        self.assertAlmostEqual(-.055, arm["risk"]["total_return_pct"])
        self.assertEqual(0, arm["net_external_flow_cny"])
        self.assertEqual(before, self.payload["market"]["rows"])
        self.assertFalse(arm["share_action_book"]["eligible_for_adoption"])

    def test_consolidation_and_sale_use_current_units_without_recharging_original_cost(self):
        attach(self.payload, 1, 2)
        self.add_sell(2)
        arm = self.arm()
        self.assertEqual([], arm["ending_lots"])
        self.assertEqual(50, arm["share_action_book"]["conversions"][0]["total_after_quantity"])
        self.assertEqual(9988, arm["daily"][-1]["cash_cny"])
        self.assertEqual(11, arm["fees_cny"])
        self.assertEqual(1, arm["additional_slippage_cny"])

    def test_actual_price_change_is_retained_instead_of_forcing_theoretical_neutral_return(self):
        for row in self.payload["market"]["rows"][2:]:
            row.update(open=6, close=6, high=7, low=4)
        self.assertEqual(10194.5, self.arm()["daily"][-1]["nav_cny"])

    def test_received_but_not_tradable_shares_cannot_be_sold_until_explicit_date(self):
        attach(self.payload, tradable_index=4)
        arm = self.arm()
        self.assertEqual(200, arm["daily"][2]["positions"][0]["quantity"])
        self.assertEqual(0, arm["daily"][2]["positions"][0]["tradable_quantity"])
        self.assertEqual(200, arm["daily"][4]["positions"][0]["tradable_quantity"])
        self.add_sell(3)
        with self.assertRaisesRegex(ValueError, "未到可卖日期"):
            self.generate()
        for source in self.payload["arms"].values():
            source["orders"][-1].update(date=self.dates[4], executed_at_utc=self.dates[4] + "T01:30:00Z")
        self.assertEqual(9988, self.arm()["daily"][-1]["nav_cny"])

    def test_fractional_lots_are_not_rounded_or_redistributed_even_when_account_total_is_integer(self):
        attach(self.payload, 1, 3)
        with self.assertRaisesRegex(ValueError, "碎股"):
            self.generate()
        attach(self.payload, 1, 2, quantity=2)
        for source in self.payload["arms"].values():
            buy = source["orders"][0]
            buy.update(quantity=1, additional_slippage_cny=.01)
            source["orders"].append(dict(copy.deepcopy(buy), order_id="BUY-2", sequence=2))
            source["share_conversion_receipts"][0]["lot_conversions"] = [
                {"buy_order_id": identity, "before_quantity": 1, "after_quantity": 1} for identity in ("BUY-1", "BUY-2")]
        with self.assertRaisesRegex(ValueError, "碎股"):
            self.generate()

    def test_all_record_lots_are_converted_once_and_cannot_be_omitted(self):
        for source in self.payload["arms"].values():
            source["orders"].append(dict(copy.deepcopy(source["orders"][0]), order_id="BUY-2", sequence=2, quantity=50, additional_slippage_cny=.25))
            source["share_conversion_receipts"][0]["lot_conversions"].append({"buy_order_id": "BUY-2", "before_quantity": 50, "after_quantity": 100})
        arm = self.arm()
        self.assertEqual(300, sum(lot["remaining"] for lot in arm["ending_lots"]))
        self.assertEqual(9989.25, arm["daily"][-1]["nav_cny"])
        self.source()["share_conversion_receipts"][0]["lot_conversions"].pop()
        with self.assertRaisesRegex(ValueError, "全部实际余股"):
            self.generate()

    def test_zero_entitlement_neither_requires_receipt_nor_allows_injection(self):
        for source in self.payload["arms"].values():
            source["orders"] = []
            source["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_CASH_ONLY")
        with self.assertRaisesRegex(ValueError, "零权益"):
            self.generate()
        for source in self.payload["arms"].values():
            source["share_conversion_receipts"] = []
        arm = self.arm()
        self.assertEqual([], arm["share_action_book"]["conversions"])
        self.assertEqual(10000, arm["daily"][-1]["nav_cny"])

    def test_bad_ratio_clock_tax_cash_or_duplicate_receipt_never_silently_changes_shares(self):
        original = copy.deepcopy(self.payload)
        mutations = (("tax_effect_cny", None), ("tax_effect_cny", 1), ("cash_effect_cny", 1),
                     ("tax_known_at_utc", self.dates[3] + "T00:00:00Z"),
                     ("receipt_known_at_utc", self.dates[2] + "T00:20:00Z"), ("receipt_known_at_utc", self.dates[2] + "T02:00:00Z"),
                     ("credited_at_utc", self.dates[2] + "T02:00:00Z"), ("tradable_from_date", self.dates[1]))
        for key, value in mutations:
            self.payload = copy.deepcopy(original)
            self.source()["share_conversion_receipts"][0][key] = value
            with self.assertRaises(ValueError):
                self.generate()
        self.payload = copy.deepcopy(original)
        self.event()["ratio_numerator"] = True
        with self.assertRaises(ValueError):
            self.generate()
        self.payload = copy.deepcopy(original)
        self.source()["share_conversion_receipts"].append(copy.deepcopy(self.source()["share_conversion_receipts"][0]))
        with self.assertRaisesRegex(ValueError, "重复"):
            self.generate()

    def test_wrong_lot_counts_hash_and_early_execution_are_rejected(self):
        source = self.source()
        source["share_conversion_receipts_sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "checksum"):
            portfolio.generate(self.spec, self.evidence, self.payload)
        source["share_conversion_receipts"][0]["lot_conversions"][0]["after_quantity"] = 201
        with self.assertRaisesRegex(ValueError, "股数"):
            self.generate()
        source["share_conversion_receipts"][0]["lot_conversions"][0]["after_quantity"] = 200
        self.add_sell(2)
        source["orders"][-1]["executed_at_utc"] = self.dates[2] + "T00:20:00Z"
        with self.assertRaisesRegex(ValueError, "尚未到账"):
            self.generate()

    def add_second_buy(self, numerator=2, denominator=1, quantity=100):
        first = next(row for row in self.evidence["observations"]["rows"] if row["partition"] == "final_holdout")
        calendar = self.evidence["calendar"]["sessions"]
        dates = calendar[calendar.index(self.dates[0]):calendar.index(self.dates[0]) + 22]
        self.evidence["observations"]["rows"].append(dict(first, observation_date=dates[1], input_cutoff=dates[1], entry_date=dates[2],
            bar_dates=dates[1:], label_dates={str(h): dates[1 + h] for h in (5, 10, 20)}))
        self.payload["market"]["rows"].append(dict(self.payload["market"]["rows"][-1], date=dates[-1]))
        self.payload["market"]["data_cutoff"] = dates[-1]
        self.payload["corporate_actions"]["coverage"]["end_date"] = dates[-1]
        price = 10 * denominator / numerator
        for source in self.payload["arms"].values():
            source["orders"].append({"order_id": "BUY-2", "sequence": 1, "security_id": 1, "observation_date": dates[1], "date": dates[2],
                "side": "BUY", "quantity": quantity, "price": price, "execution_allowed": True, "complete_order": True,
                "fees_cny": {"commission": 5}, "additional_slippage_cny": float(portfolio.money(Decimal(str(price)) * quantity / 2000))})
            source["opportunities"].append({"security_id": 1, "observation_date": dates[1], "status": "FILLED"})
        self.evidence["execution"]["portfolio_pretrade"] = pretrade_fixture.policy()
        pretrade_fixture.snapshots(self.payload, self.evidence, volume=1000)
        for source in self.payload["arms"].values():
            source["orders"][-1]["decision_limit_price"] = price
            source["pretrade_snapshots"][-1]["marks"][0]["price"] = price
            source["pretrade_snapshots_sha256"] = portfolio.digest(source["pretrade_snapshots"])

    def test_pretrade_replays_new_shares_and_adjusts_reference_volume_without_mutating_raw_bars(self):
        self.add_second_buy()
        arm = self.arm()
        row = arm["pretrade_review"]["orders"][1]
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", row["status"])
        self.assertEqual(2000, row["reference_volume_shares"])
        self.assertEqual(5, row["reference_participation_pct"])
        self.assertEqual(5, len(row["reference_volume_adjustments"]))
        self.assertEqual(300, arm["ending_lots"][0]["remaining"] + arm["ending_lots"][1]["remaining"])
        self.assertEqual(1000, self.source()["pretrade_snapshots"][1]["liquidity_bars"][0]["volume"])
        source = self.source()
        source["pretrade_snapshots"][1]["as_of_utc"] = self.dates[2] + "T00:20:00Z"
        source["orders"][1]["submitted_at_utc"] = self.dates[2] + "T00:21:00Z"
        source["pretrade_snapshots_sha256"] = portfolio.digest(source["pretrade_snapshots"])
        row = self.arm()["pretrade_review"]["orders"][1]
        self.assertEqual("INPUT_GAPS", row["status"])
        self.assertIn("未来到账", row["detail"])

    def test_consolidation_reference_capacity_boundary_uses_exact_fraction(self):
        attach(self.payload, 1, 3, quantity=300)
        self.add_second_buy(1, 3)
        self.evidence["execution"]["portfolio_ledger"].update(max_position_weight_pct=100, max_gross_weight_pct=100)
        self.evidence["execution"]["portfolio_pretrade"].update(max_industry_weight_pct=100, max_reference_participation_pct=30)
        row = self.arm()["pretrade_review"]["orders"][1]
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", row["status"])
        self.assertEqual(30, row["reference_participation_pct"])
        self.assertEqual("1000", row["reference_volume_adjustments"][0]["current_unit_numerator"])
        self.assertEqual("3", row["reference_volume_adjustments"][0]["current_unit_denominator"])

    def test_new_buyer_uses_current_units_without_inheriting_rights_or_unlocking_t0(self):
        self.add_second_buy()
        for source in self.payload["arms"].values():
            source["orders"].append({"order_id": "SELL-NEW", "sequence": 2, "security_id": 1, "observation_date": self.dates[1],
                "date": self.dates[2], "side": "SELL", "quantity": 100, "price": 5, "execution_allowed": True, "complete_order": True,
                "fees_cny": {"commission": 5, "sell_tax": .5}, "additional_slippage_cny": .25,
                "allocations": [{"buy_order_id": "BUY-2", "quantity": 100}], "executed_at_utc": self.dates[2] + "T01:32:00Z"})
        with self.assertRaisesRegex(ValueError, "同日卖出"):
            self.generate()
        for source in self.payload["arms"].values():
            source["orders"] = source["orders"][1:2]
            source["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_NO_OLD_ENTITLEMENT")
            source["share_conversion_receipts"] = []
            source["pretrade_snapshots"] = source["pretrade_snapshots"][1:2]
            source["pretrade_snapshots_sha256"] = portfolio.digest(source["pretrade_snapshots"])
        arm = self.arm()
        self.assertEqual([], arm["share_action_book"]["conversions"])
        self.assertEqual(100, arm["ending_lots"][0]["remaining"])
        self.assertEqual(0, arm["daily"][2]["positions"][0]["tradable_quantity"])
        self.assertEqual(2000, arm["pretrade_review"]["orders"][0]["reference_volume_shares"])
        source = self.source()
        snapshot = source["pretrade_snapshots"][0]
        snapshot["as_of_utc"] = self.dates[2] + "T00:50:00Z"
        snapshot["marks"][0].update(price_observed_at_utc=snapshot["as_of_utc"], price_known_at_utc=snapshot["as_of_utc"])
        source["pretrade_snapshots_sha256"] = portfolio.digest(source["pretrade_snapshots"])
        row = self.arm()["pretrade_review"]["orders"][0]
        self.assertEqual("INPUT_GAPS", row["status"])
        self.assertIn("股数单位未确定", row["detail"])

    def test_sequential_split_then_consolidation_keeps_original_lot_and_cannot_unlock_early(self):
        second = dict(self.event(), event_id="SHARE-2", type="SHARE_CONSOLIDATION", record_date=self.dates[3], effective_date=self.dates[4],
                      ratio_numerator=1, ratio_denominator=2, terms_known_at_utc=self.dates[3] + "T00:00:00Z")
        self.payload["corporate_actions"]["events"].append(second)
        for row in self.payload["market"]["rows"][4:]:
            row.update(open=10, close=10, high=12, low=8)
        for source in self.payload["arms"].values():
            source["share_conversion_receipts"].append(dict(copy.deepcopy(source["share_conversion_receipts"][0]), receipt_id="SHARE-RECEIPT-2", event_id="SHARE-2",
                credited_at_utc=self.dates[4] + "T00:30:00Z", tax_known_at_utc=self.dates[3] + "T08:00:00Z", tradable_from_date=self.dates[4],
                receipt_known_at_utc=self.dates[4] + "T00:40:00Z",
                lot_conversions=[{"buy_order_id": "BUY-1", "before_quantity": 200, "after_quantity": 100}]))
        arm = self.arm()
        self.assertEqual(100, arm["ending_lots"][0]["remaining"])
        self.assertEqual("BUY-1", arm["ending_lots"][0]["buy_order_id"])
        self.assertEqual(9994.5, arm["daily"][-1]["nav_cny"])
        self.source()["share_conversion_receipts"][0]["tradable_from_date"] = self.dates[6]
        with self.assertRaisesRegex(ValueError, "提前解除"):
            self.generate()

    def test_share_conversion_is_not_external_funding_and_missing_mark_is_not_repaired(self):
        flow_fixture.enable(self.evidence)
        flow_fixture.receipts(self.payload, [flow_fixture.flow(self.dates[3])])
        arm = self.arm()
        self.assertEqual(10994.5, arm["daily"][-1]["nav_cny"])
        self.assertAlmostEqual(-.055, arm["risk"]["total_return_pct"])
        self.payload["market"]["rows"] = [row for row in self.payload["market"]["rows"] if row["date"] != self.dates[2]]
        arm = self.arm()
        self.assertEqual("VALUATION_INCOMPLETE", arm["status"])
        self.assertEqual(200, arm["daily"][2]["positions"][0]["quantity"])
        self.assertEqual(200, arm["daily"][2]["positions"][0]["tradable_quantity"])
        self.assertIsNone(arm["risk"]["total_return_pct"])

    def test_complete_flag_old_policy_and_mixed_or_bonus_actions_remain_blocked(self):
        self.source()["share_action_records_complete"] = False
        self.assertIn("SHARE_ACTION_RECORDS_INCOMPLETE", self.arm()["blocking_reasons"])
        self.source()["share_action_records_complete"] = True
        self.evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = "REJECT_ACTION_WINDOWS"
        self.assertIn("CORPORATE_ACTION_WINDOW_UNSUPPORTED", self.arm()["blocking_reasons"])
        enable(self.evidence)
        self.payload["corporate_actions"]["events"].append({"type": "CASH_DIVIDEND"})
        self.assertIn("CORPORATE_ACTION_WINDOW_UNSUPPORTED", self.arm()["blocking_reasons"])

    def test_source_publication_must_include_actual_share_and_tax_visibility_clocks(self):
        source = self.source()
        source["share_conversion_receipts"][0]["tax_known_at_utc"] = self.dates[-1] + "T07:01:00Z"
        reseal(self.payload)
        self.evidence["execution"]["portfolio_source_audit"] = audit_fixture.policy()
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        review = source_audit.audit(self.spec, self.evidence, self.payload, self.dates)
        self.assertIn("DECLARED_TIME_INVALID", {row["code"] for row in review["components"]["arms.A_BASELINE"]["issues"]})


class RegisteredShareReorganizationsTest(unittest.TestCase):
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

    def test_pipeline_seals_all_windows_original_prices_and_share_receipts_without_adopting(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs, output = self.inputs(spec, evidence), self.fixture.root / "runs"
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        self.assertEqual(5, len(report["scopes"]))
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        for scope in report["scopes"].values():
            self.assertAlmostEqual(-.055, scope["report"]["arms"]["A_BASELINE"]["risk"]["total_return_pct"])
        self.assertIn("research_share_reorganizations.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_revert_policy_after_viewing(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_ledger"]["corporate_action_policy"] = "REJECT_ACTION_WINDOWS"
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        changed_spec, changed_evidence = pipeline.context(changed)
        inputs = self.inputs(changed_spec, changed_evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
