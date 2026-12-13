"""Synthetic pre-submit snapshots. No real trading, quote requests, or probability claims."""

import copy
import sys
import unittest
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_pretrade_risk as pretrade
import test_research_portfolio as portfolio_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_protocol as protocol_fixture


def policy():
    return {"method": "LIMIT_PRICE_STRESS_WITH_PRIOR_SESSION_VOLUME", "lookback_sessions": 5,
            "max_reference_participation_pct": 10, "max_industry_weight_pct": 40,
            "max_mark_age_seconds": 60, "pending_order_policy": "EXPLICIT_NONE_AT_SNAPSHOT"}


def snapshots(payload, evidence, volume=2000):
    calendar = evidence["calendar"]["sessions"]
    for arm in payload["arms"].values():
        rows, holdings = [], {}
        for order in arm["orders"]:
            as_of = datetime.fromisoformat(order["date"]).replace(hour=1, minute=30, tzinfo=timezone.utc) + timedelta(minutes=order["sequence"])
            stamp = lambda value: value.strftime("%Y-%m-%dT%H:%M:%SZ")
            order.update(submitted_at_utc=stamp(as_of + timedelta(seconds=1)), executed_at_utc=stamp(as_of + timedelta(seconds=2)))
            if order["side"] == "BUY":
                order.update(decision_order_type="LIMIT", decision_limit_price=10)
                position = calendar.index(order["date"])
                rows.append({"schema_version": "hengce.quant.pretrade-snapshot.v1", "order_id": order["order_id"],
                             "source_reference": "SYNTHETIC_PRE_SUBMIT_ONLY", "as_of_utc": stamp(as_of),
                             "price_basis": "RAW_UNADJUSTED", "currency": "CNY", "volume_unit": "SHARES", "pending_reservations": [],
                             "marks": [{"security_id": identity, "price": 10, "price_observed_at_utc": stamp(as_of), "price_known_at_utc": stamp(as_of),
                                        "industry_id": "SYNTHETIC_INDUSTRY", "industry_known_at_utc": "2020-01-01T00:00:00Z"}
                                       for identity in sorted(set(holdings) | {order["security_id"]})],
                             "liquidity_bars": [{"security_id": order["security_id"], "date": date, "volume": volume,
                                                 "published_at_utc": date + "T07:01:00Z"} for date in calendar[position - 5:position]]})
            count = holdings.get(order["security_id"], 0) + (order["quantity"] if order["side"] == "BUY" else -order["quantity"])
            if count:
                holdings[order["security_id"]] = count
            else:
                holdings.pop(order["security_id"], None)
        arm["pretrade_snapshots"] = rows
        arm["pretrade_snapshots_sha256"] = portfolio.digest(rows)
    portfolio_fixture.reseal(payload)


class ResearchPretradeRiskTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        self.fixture.documents["execution"].update(portfolio_ledger=portfolio_fixture.config(), portfolio_pretrade=policy())
        self.fixture.save_document("execution")
        self.spec, self.evidence = self.fixture.spec, self.fixture.documents
        self.payload = portfolio_fixture.fixture_payload(self.spec, self.evidence)
        snapshots(self.payload, self.evidence)

    def generate(self):
        portfolio_fixture.reseal(self.payload)
        for source in self.payload["arms"].values():
            if "pretrade_snapshots" in source:
                source["pretrade_snapshots_sha256"] = portfolio.digest(source["pretrade_snapshots"])
        return portfolio.generate(self.spec, self.evidence, self.payload)

    def source(self):
        return self.payload["arms"]["A_BASELINE"]

    def review(self):
        return self.generate()["arms"]["A_BASELINE"]["pretrade_review"]

    def test_limit_price_cash_and_marks_hand_calculation_does_not_use_daily_close(self):
        arm = self.generate()["arms"]["A_BASELINE"]
        review, row = arm["pretrade_review"], arm["pretrade_review"]["orders"][0]
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", review["status"])
        self.assertEqual(1005.5, row["reserved_debit_cny"])
        self.assertEqual(8994.5, row["stress_cash_after_cny"])
        self.assertEqual(9994.5, row["stress_nav_cny"])
        self.assertAlmostEqual(1000 / 9994.5 * 100, row["position_weights_pct"]["1"])
        self.assertEqual(10194.5, arm["daily"][1]["nav_cny"])
        self.assertEqual(5, row["reference_participation_pct"])
        self.assertFalse(review["execution_capacity_proven"])
        self.assertFalse(review["buy_allowed"])

    def test_missing_snapshots_or_missing_order_limit_are_gaps_without_deleting_returns(self):
        source = self.source()
        saved = source.pop("pretrade_snapshots")
        del source["pretrade_snapshots_sha256"]
        result = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual("INPUT_GAPS", result["pretrade_review"]["status"])
        self.assertEqual("PRETRADE_SNAPSHOT_MISSING", result["pretrade_review"]["orders"][0]["reason"])
        self.assertEqual(2, len(result["transactions"]))
        self.assertAlmostEqual(.8785, result["risk"]["total_return_pct"])
        source["pretrade_snapshots"] = saved
        del source["orders"][0]["decision_limit_price"]
        self.assertEqual("INPUT_GAPS", self.review()["status"])

    def test_actual_affordable_fill_does_not_hide_insufficient_limit_reserved_cash(self):
        self.source()["orders"][0]["decision_limit_price"] = 100
        row = self.review()["orders"][0]
        self.assertIn("INSUFFICIENT_LIMIT_PRICE_RESERVED_CASH", row["breaches"])
        self.assertEqual(-15, row["stress_cash_after_cny"])
        self.assertEqual(10087.85, self.generate()["arms"]["A_BASELINE"]["daily"][-1]["nav_cny"])

    def test_position_gross_and_industry_limits_keep_breaches_and_original_orders(self):
        ledger = self.evidence["execution"]["portfolio_ledger"]
        ledger.update(max_position_weight_pct=1, max_gross_weight_pct=1)
        self.evidence["execution"]["portfolio_pretrade"]["max_industry_weight_pct"] = 1
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual({"SINGLE_POSITION_WEIGHT_LIMIT", "GROSS_WEIGHT_LIMIT", "INDUSTRY_WEIGHT_LIMIT"}, set(arm["pretrade_review"]["orders"][0]["breaches"]))
        self.assertEqual(2, len(arm["transactions"]))
        self.assertTrue(arm["limit_breaches"])

    def test_all_existing_holdings_are_marked_and_same_industry_values_are_added(self):
        source = self.source()
        snapshot = copy.deepcopy(source["pretrade_snapshots"][0])
        snapshot["marks"].append(dict(snapshot["marks"][0], security_id=2))
        config = dict(policy(), max_industry_weight_pct=15)
        ledger = dict(self.evidence["execution"]["portfolio_ledger"], max_positions=1)
        args = (config, ledger, snapshot, source["orders"][0], Decimal(9000), {2: 100}, [], 0, self.evidence["calendar"]["sessions"])
        row = pretrade.assess(*args)
        self.assertEqual({"INDUSTRY_WEIGHT_LIMIT", "POSITION_COUNT_LIMIT"}, set(row["breaches"]))
        self.assertAlmostEqual(2000 / 9994.5 * 100, row["industry_weights_pct"]["SYNTHETIC_INDUSTRY"])
        snapshot["marks"].pop()
        with self.assertRaisesRegex(ValueError, "全部实际持仓"):
            pretrade.assess(*args)

    def test_future_stale_marks_and_future_industry_are_gaps(self):
        snapshot = self.source()["pretrade_snapshots"][0]
        original = copy.deepcopy(snapshot)
        for key, value in (("price_known_at_utc", snapshot["as_of_utc"].replace("01:31", "01:32")),
                           ("price_known_at_utc", snapshot["as_of_utc"].replace("01:31", "01:29")),
                           ("industry_known_at_utc", "2025-01-01T00:00:00Z"), ("industry_id", None)):
            snapshot.clear()
            snapshot.update(copy.deepcopy(original))
            snapshot["marks"][0][key] = value
            self.assertEqual("INPUT_GAPS", self.review()["status"])

    def test_snapshot_cannot_follow_submission_or_use_same_day_future_fill_state(self):
        source = self.source()
        snapshot = source["pretrade_snapshots"][0]
        snapshot["as_of_utc"] = source["orders"][0]["submitted_at_utc"]
        self.assertEqual("INPUT_GAPS", self.review()["status"])
        self.add_second_buy()
        source["orders"][0]["executed_at_utc"] = source["orders"][0]["executed_at_utc"].replace("01:31", "01:34")
        result = self.review()
        self.assertEqual(1, result["gap_buy_orders"])
        self.assertIn("同日成交", result["orders"][1]["detail"])

    def add_second_buy(self, volume=2000):
        for source in self.payload["arms"].values():
            source["orders"].insert(1, dict(copy.deepcopy(source["orders"][0]), order_id="BUY-2", sequence=2))
        snapshots(self.payload, self.evidence, volume)

    def test_capacity_uses_gross_account_day_quantity_not_each_order_separately(self):
        self.add_second_buy(volume=1000)
        review = self.review()
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", review["orders"][0]["status"])
        self.assertEqual("BREACHES_FOUND", review["orders"][1]["status"])
        self.assertEqual(20, review["orders"][1]["reference_participation_pct"])
        self.assertIn("PRIOR_SESSION_VOLUME_REFERENCE_LIMIT", review["orders"][1]["breaches"])
        self.assertEqual(3, len(self.generate()["arms"]["A_BASELINE"]["transactions"]))

    def test_current_day_volume_missing_dates_future_release_and_bad_units_are_gaps(self):
        source = self.source()
        original = copy.deepcopy(source["pretrade_snapshots"])
        changes = (lambda rows: rows.pop(), lambda rows: rows[-1].update(date=source["orders"][0]["date"]),
                   lambda rows: rows[0].update(published_at_utc="2025-01-01T00:00:00Z"),
                   lambda rows: rows[0].update(published_at_utc=rows[0]["date"] + "T06:00:00Z"),
                   lambda rows: rows[0].update(security_id=2), lambda rows: rows[0].update(volume=.1))
        for change in changes:
            source["pretrade_snapshots"] = copy.deepcopy(original)
            change(source["pretrade_snapshots"][0]["liquidity_bars"])
            self.assertEqual("INPUT_GAPS", self.review()["status"])

    def test_zero_reference_volume_and_fill_above_declared_limit_are_not_passes(self):
        for row in self.source()["pretrade_snapshots"][0]["liquidity_bars"]:
            row["volume"] = 0
        self.source()["orders"][0]["decision_limit_price"] = 9
        row = self.review()["orders"][0]
        self.assertIn("ZERO_PRIOR_SESSION_REFERENCE_VOLUME", row["breaches"])
        self.assertIn("RECEIPT_FILL_ABOVE_DECLARED_LIMIT", row["breaches"])
        self.assertIsNone(row["reference_participation_pct"])

    def test_pending_unknown_or_nonempty_reservations_are_never_assumed_free_cash(self):
        snapshot = self.source()["pretrade_snapshots"][0]
        for value in (None, [{"order_id": "OTHER", "reserved_cny": 5000}]):
            snapshot["pending_reservations"] = value
            self.assertEqual("INPUT_GAPS", self.review()["status"])

    def test_recent_receipt_cannot_make_stale_price_fresh_or_market_order_a_limit(self):
        snapshot = self.source()["pretrade_snapshots"][0]
        snapshot["marks"][0]["price_observed_at_utc"] = snapshot["as_of_utc"].replace("01:31", "01:29")
        self.assertEqual("INPUT_GAPS", self.review()["status"])
        snapshot["marks"][0]["price_observed_at_utc"] = snapshot["as_of_utc"]
        snapshot["marks"][0]["industry_id"] = "UNKNOWN"
        self.assertEqual("INPUT_GAPS", self.review()["status"])
        snapshot["marks"][0]["industry_id"] = "SYNTHETIC_INDUSTRY"
        self.source()["orders"][0]["decision_order_type"] = "MARKET"
        self.assertEqual("INPUT_GAPS", self.review()["status"])

    def test_incomplete_original_account_keeps_unknown_buy_count_and_does_not_parse_fake_state(self):
        self.source().update(execution_complete=False, orders=[{}])
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual("ACCOUNT_INCOMPLETE", arm["pretrade_review"]["status"])
        self.assertIsNone(arm["pretrade_review"]["expected_buy_orders"])
        self.assertEqual([], arm["transactions"])
        del self.evidence["execution"]["portfolio_pretrade"]
        self.assertEqual("NOT_CONFIGURED", self.review()["status"])

    def test_snapshot_hash_duplicate_and_unrelated_order_bindings_are_rejected(self):
        source = self.source()
        source["pretrade_snapshots_sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "checksum"):
            portfolio.generate(self.spec, self.evidence, self.payload)
        source["pretrade_snapshots"].append(copy.deepcopy(source["pretrade_snapshots"][0]))
        with self.assertRaisesRegex(ValueError, "重复或错绑"):
            self.generate()
        source["pretrade_snapshots"][-1]["order_id"] = "SELL-1"
        with self.assertRaisesRegex(ValueError, "重复或错绑"):
            self.generate()

    def test_unconfigured_no_buy_and_incomplete_account_are_separate_states(self):
        config = self.evidence["execution"].pop("portfolio_pretrade")
        self.assertEqual("NOT_CONFIGURED", self.review()["status"])
        self.evidence["execution"]["portfolio_pretrade"] = config
        self.source()["execution_complete"] = False
        self.assertEqual("ACCOUNT_INCOMPLETE", self.review()["status"])
        self.source()["execution_complete"] = True
        self.source()["orders"] = []
        self.source()["pretrade_snapshots"] = []
        self.source()["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_ONLY")
        review = self.review()
        self.assertEqual("NO_BUY_ORDERS", review["status"])
        self.assertEqual(0, review["checked_buy_orders"])

    def test_policy_is_bounded_and_cannot_add_an_unimplemented_execution_claim(self):
        for key, value in (("lookback_sessions", True), ("lookback_sessions", 1), ("max_mark_age_seconds", 301),
                           ("max_industry_weight_pct", float("nan")), ("max_reference_participation_pct", 101),
                           ("pending_order_policy", "IGNORE"), ("real_capacity_proven", True)):
            invalid = dict(policy(), **{key: value})
            with self.assertRaises(ValueError):
                pretrade.validate_policy(invalid)


class RegisteredPretradeRiskTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        windows_fixture.configure(self.fixture)
        self.fixture.documents["execution"]["portfolio_pretrade"] = policy()
        self.fixture.save_document("execution")

    def test_pipeline_retains_all_scopes_and_reasons_without_adopting(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs = windows_fixture.payload(spec, evidence)
        for source in inputs["scope_inputs"].values():
            snapshots(source, evidence)
        source = inputs["scope_inputs"]["rolling_2"]["arms"]["C_KRONOS"]
        source["pretrade_snapshots"] = []
        source["pretrade_snapshots_sha256"] = portfolio.digest([])
        result = pipeline.verify_record(pipeline.run(bundle, "build-portfolio-validation", inputs, self.fixture.root / "runs"))["result"]
        self.assertEqual(5, len(result["scopes"]))
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", result["scopes"]["rolling_1"]["report"]["arms"]["C_KRONOS"]["pretrade_review"]["status"])
        self.assertIn("rolling_2:PRETRADE:C_KRONOS:INPUT_GAPS", result["arms"]["C_KRONOS"]["reasons"])
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in result["arms"].values()))
        self.assertIn("research_pretrade_risk.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_relax_participation_after_results(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", windows_fixture.payload(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_pretrade"]["max_reference_participation_pct"] = 20
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        changed_spec, changed_evidence = pipeline.context(changed)
        inputs = windows_fixture.payload(changed_spec, changed_evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
