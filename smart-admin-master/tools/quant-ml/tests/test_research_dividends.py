"""Synthetic cash dividends, with explicit tax evidence. No inferred tax rates or market returns."""

import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_dividends as dividends
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_source_audit as source_audit
import test_research_cash_flows as flow_fixture
import test_research_portfolio as portfolio_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_pretrade_risk as pretrade_fixture
import test_research_protocol as protocol_fixture
import test_research_source_audit as audit_fixture


def enable(evidence):
    evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = dividends.POLICY


def attach(payload, tax=20, keep_sell=False):
    dates = sorted({row["date"] for row in payload["market"]["rows"]})
    identity = payload["corporate_actions"]["coverage"]["security_ids"][0]
    for index, row in enumerate(payload["market"]["rows"]):
        row["close"] = 10 if index < 2 else 9
        row["low"] = 8
    event = {"event_id": "DIV-1", "type": "CASH_DIVIDEND", "security_id": identity,
             "record_date": dates[1], "ex_date": dates[2], "pay_date": dates[4], "currency": "CNY",
             "gross_cash_per_share_cny": 1, "recognition_at_utc": dates[2] + "T00:30:00Z",
             "terms_known_at_utc": dates[1] + "T00:00:00Z", "source_reference": "SYNTHETIC_DIVIDEND_TERMS"}
    payload["corporate_actions"]["events"] = [event]
    for source in payload["arms"].values():
        if not keep_sell:
            source["orders"] = source["orders"][:1]
        else:
            source["orders"][1].update(price=9, fees_cny={"commission": 5, "sell_tax": .9}, additional_slippage_cny=.45)
        for order in source["orders"]:
            order["executed_at_utc"] = order["date"] + "T01:30:00Z"
        source["dividend_records_complete"] = True
        source["dividend_tax_assessments"] = [{"event_id": "DIV-1", "eligible_quantity": 100, "final_tax_cny": tax,
                                                "known_at_utc": dates[2] + "T00:00:00Z", "source_reference": "SYNTHETIC_FINAL_ACCOUNT_TAX"}]
        source["dividend_receipts"] = [{"receipt_id": "DIV-RECEIPT-1", "event_id": "DIV-1", "date": dates[4],
                                       "posted_at_utc": dates[4] + "T07:02:00Z", "gross_cny": 100,
                                       "tax_withheld_cny": tax, "net_cny": 100 - tax, "source_reference": "SYNTHETIC_DIVIDEND_RECEIPT"}]
    reseal(payload)


def reseal(payload):
    portfolio_fixture.reseal(payload)
    for source in payload["arms"].values():
        for field in ("dividend_receipts", "dividend_tax_assessments"):
            if field in source:
                source[field + "_sha256"] = portfolio.digest(source[field])


class ResearchDividendsTest(unittest.TestCase):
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

    def test_zero_final_tax_receivable_offsets_ex_price_drop_and_payment_is_not_second_income(self):
        attach(self.payload, tax=0)
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual(9994.5, arm["daily"][1]["nav_cny"])
        self.assertEqual(9994.5, arm["daily"][2]["nav_cny"])
        self.assertEqual(100, arm["daily"][2]["dividend_gross_receivable_cny"])
        self.assertEqual(8994.5, arm["daily"][2]["cash_cny"])
        self.assertEqual(9094.5, arm["daily"][4]["cash_cny"])
        self.assertEqual(0, arm["daily"][4]["dividend_gross_receivable_cny"])
        self.assertEqual(9994.5, arm["daily"][4]["nav_cny"])
        self.assertEqual(0, arm["net_external_flow_cny"])
        self.assertAlmostEqual(-.055, arm["risk"]["total_return_pct"])

    def test_known_final_tax_is_reserved_on_ex_date_and_released_with_full_withholding(self):
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual(20, arm["daily"][2]["dividend_tax_liability_cny"])
        self.assertEqual(9974.5, arm["daily"][2]["nav_cny"])
        self.assertEqual(9074.5, arm["daily"][4]["cash_cny"])
        self.assertEqual(0, arm["daily"][4]["dividend_tax_liability_cny"])
        self.assertEqual(9974.5, arm["daily"][-1]["nav_cny"])
        self.assertAlmostEqual(-.255, arm["risk"]["total_return_pct"])
        self.assertEqual(100, arm["dividend_book"]["accruals"][0]["eligible_quantity"])
        self.assertEqual(80, arm["dividend_book"]["cash_settlements"][0]["signed_amount_cny"])

    def test_ex_day_sale_keeps_record_entitlement_and_future_buyer_cannot_inherit_it(self):
        self.payload = portfolio_fixture.fixture_payload(self.spec, self.evidence)
        attach(self.payload, keep_sell=True)
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual([], arm["ending_lots"])
        self.assertEqual(9968.15, arm["daily"][-1]["cash_cny"])
        self.assertEqual(100, arm["dividend_book"]["accruals"][0]["eligible_quantity"])
        source = copy.deepcopy(self.source())
        source["dividend_tax_assessments"] = []
        source["dividend_receipts"] = []
        for field in ("dividend_receipts", "dividend_tax_assessments"):
            source[field + "_sha256"] = portfolio.digest(source[field])
        book = dividends.DividendBook([self.event()], source, self.dates, self.evidence["calendar"]["sessions"], [1])
        book.record_close(self.dates[1], {"SOLD": {"security_id": 1, "remaining": 0}})
        book.open_session(self.dates[2], [])
        self.assertEqual([], book.accruals)
        self.assertEqual([], book.close_receipts(self.dates[4]))
        source["dividend_receipts"] = copy.deepcopy(self.source()["dividend_receipts"])
        source["dividend_receipts_sha256"] = portfolio.digest(source["dividend_receipts"])
        book = dividends.DividendBook([self.event()], source, self.dates, self.evidence["calendar"]["sessions"], [1])
        book.record_close(self.dates[1], {})
        book.open_session(self.dates[2], [])
        with self.assertRaisesRegex(ValueError, "零权益"):
            book.close_receipts(self.dates[4])

    def test_missing_or_later_tax_assessment_never_becomes_automatic_zero_tax(self):
        original = copy.deepcopy(self.payload)
        for late in (False, True):
            self.payload = copy.deepcopy(original)
            for source in self.payload["arms"].values():
                if late:
                    source["dividend_tax_assessments"][0]["known_at_utc"] = self.dates[4] + "T07:00:00Z"
                else:
                    source["dividend_tax_assessments"] = []
                    source["dividend_receipts"][0].update(tax_withheld_cny=0, net_cny=100)
            report = self.generate()
            arm = report["arms"]["A_BASELINE"]
            self.assertEqual("DIVIDEND_TAX_UNRESOLVED", arm["status"])
            self.assertTrue(all(row["performance_nav_cny"] is None for row in arm["daily"][2:]))
            self.assertIsNone(arm["risk"]["total_return_pct"])
            self.assertIsNone(report["comparisons"]["B_CALIBRATION_EV"]["net_return_delta_pp"])
            self.assertIsNone(arm["daily"][-1]["dividend_tax_liability_cny"])
            self.assertIn("DIV-1", arm["dividend_book"]["unresolved_tax"])
            self.assertEqual(9074.5 if late else 9094.5, arm["daily"][-1]["cash_cny"])

    def test_unsupported_deferred_tax_mismatches_missing_and_duplicate_receipts_fail_closed(self):
        original = copy.deepcopy(self.payload)
        changes = (lambda source: source["dividend_tax_assessments"][0].update(eligible_quantity=99),
                   lambda source: source["dividend_receipts"][0].update(gross_cny=101, net_cny=81),
                   lambda source: source["dividend_receipts"][0].update(tax_withheld_cny=0, net_cny=100),
                   lambda source: source.update(dividend_receipts=[]),
                   lambda source: source["dividend_receipts"].append(copy.deepcopy(source["dividend_receipts"][0])),
                   lambda source: source["dividend_receipts"][0].update(event_id="ANOTHER_ACCOUNT"))
        for change in changes:
            self.payload = copy.deepcopy(original)
            change(self.source())
            with self.assertRaises(ValueError):
                self.generate()
        self.payload = copy.deepcopy(original)
        self.source()["dividend_receipts_sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "checksum"):
            portfolio.generate(self.spec, self.evidence, self.payload)

    def test_unpaid_future_dividend_stays_a_receivable_and_not_spendable_cash(self):
        calendar = self.evidence["calendar"]["sessions"]
        self.event()["pay_date"] = calendar[calendar.index(self.dates[-1]) + 2]
        for source in self.payload["arms"].values():
            source["dividend_receipts"] = []
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual(8994.5, arm["daily"][-1]["cash_cny"])
        self.assertEqual(100, arm["dividend_book"]["ending_gross_receivable_cny"])
        self.assertEqual(20, arm["dividend_book"]["ending_tax_liability_cny"])
        self.assertEqual(9974.5, arm["daily"][-1]["nav_cny"])

    def test_future_dividend_cannot_finance_record_day_purchase(self):
        for source in self.payload["arms"].values():
            source["orders"][0].update(quantity=1000, fees_cny={"commission": 10}, additional_slippage_cny=5)
        with self.assertRaisesRegex(ValueError, "现金不足"):
            self.generate()

    def test_multiple_buy_lots_use_total_record_close_quantity_once(self):
        for source in self.payload["arms"].values():
            source["orders"].append(dict(copy.deepcopy(source["orders"][0]), order_id="BUY-2", sequence=2, quantity=50, additional_slippage_cny=.25))
            source["dividend_tax_assessments"][0].update(eligible_quantity=150, final_tax_cny=30)
            source["dividend_receipts"][0].update(gross_cny=150, tax_withheld_cny=30, net_cny=120)
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual(1, len(arm["dividend_book"]["accruals"]))
        self.assertEqual(150, arm["dividend_book"]["accruals"][0]["eligible_quantity"])
        self.assertEqual(9959.25, arm["daily"][-1]["nav_cny"])

    def test_dividend_receipt_cannot_repair_missing_ex_date_stock_valuation(self):
        self.payload["market"]["rows"] = [row for row in self.payload["market"]["rows"] if row["date"] != self.dates[2]]
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual("VALUATION_INCOMPLETE", arm["status"])
        self.assertEqual(100, arm["daily"][2]["dividend_gross_receivable_cny"])
        self.assertEqual(9074.5, arm["daily"][4]["cash_cny"])
        self.assertEqual(9974.5, arm["daily"][4]["nav_cny"])
        self.assertTrue(all(row["performance_nav_cny"] is None for row in arm["daily"][2:]))
        self.assertIsNone(arm["risk"]["total_return_pct"])

    def test_bad_dates_units_visibility_duplicate_terms_and_unknown_actions_are_not_inferred(self):
        original = copy.deepcopy(self.payload)
        changes = (("currency", "USD"), ("record_date", "2023-01-01"), ("ex_date", self.dates[3]),
                   ("pay_date", self.dates[1]), ("terms_known_at_utc", self.dates[3] + "T00:00:00Z"),
                   ("recognition_at_utc", self.dates[2] + "T02:00:00Z"), ("security_id", 2),
                   ("gross_cash_per_share_cny", .1))
        for key, value in changes:
            self.payload = copy.deepcopy(original)
            self.event()[key] = value
            with self.assertRaises(ValueError):
                self.generate()
        self.payload = copy.deepcopy(original)
        self.payload["corporate_actions"]["events"].append(dict(self.event(), event_id="DIV-2"))
        with self.assertRaisesRegex(ValueError, "重复"):
            self.generate()
        self.payload = copy.deepcopy(original)
        self.event()["type"] = "SPLIT"
        report = self.generate()
        self.assertTrue(all("CORPORATE_ACTION_WINDOW_UNSUPPORTED" in row["blocking_reasons"] for row in report["arms"].values()))

    def test_dividend_cash_and_external_withdrawal_follow_actual_clock_not_net_total(self):
        attach(self.payload, tax=0)
        flow_fixture.enable(self.evidence)
        row = flow_fixture.flow(self.dates[4], 9000, "WITHDRAWAL")
        row["posted_at_utc"] = self.dates[4] + "T07:03:00Z"
        flow_fixture.receipts(self.payload, [row])
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual(94.5, arm["daily"][4]["cash_cny"])
        self.assertEqual(-9000, arm["net_external_flow_cny"])
        self.assertAlmostEqual(-.055, arm["risk"]["total_return_pct"])
        row["posted_at_utc"] = self.dates[4] + "T07:01:00Z"
        flow_fixture.receipts(self.payload, [row])
        with self.assertRaisesRegex(ValueError, "出金现金不足"):
            self.generate()
        row["posted_at_utc"] = self.dates[4] + "T07:02:00Z"
        flow_fixture.receipts(self.payload, [row])
        with self.assertRaisesRegex(ValueError, "同秒"):
            self.generate()

    def add_second_buy(self, observed_index):
        first = next(row for row in self.evidence["observations"]["rows"] if row["partition"] == "final_holdout")
        calendar = self.evidence["calendar"]["sessions"]
        start = calendar.index(self.dates[0])
        dates = calendar[start:start + observed_index + 21]
        self.evidence["observations"]["rows"].append(dict(first, observation_date=dates[observed_index], input_cutoff=dates[observed_index],
                  entry_date=dates[observed_index + 1], bar_dates=dates[observed_index:],
                  label_dates={str(h): dates[observed_index + h] for h in (5, 10, 20)}))
        for date in dates[len(self.dates):]:
            self.payload["market"]["rows"].append(dict(self.payload["market"]["rows"][-1], date=date))
        self.payload["market"]["data_cutoff"] = dates[-1]
        self.payload["corporate_actions"]["coverage"]["end_date"] = dates[-1]
        for source in self.payload["arms"].values():
            source["orders"].append(dict(copy.deepcopy(source["orders"][0]), order_id="BUY-2", date=dates[observed_index + 1],
                       observation_date=dates[observed_index], price=9, additional_slippage_cny=.45))
            source["opportunities"].append({"security_id": 1, "observation_date": dates[observed_index], "status": "FILLED"})
        self.evidence["execution"]["portfolio_pretrade"] = pretrade_fixture.policy()
        pretrade_fixture.snapshots(self.payload, self.evidence)

    def test_pretrade_includes_known_receivable_in_nav_without_turning_it_into_cash(self):
        self.add_second_buy(1)
        report = self.generate()
        review = report["arms"]["A_BASELINE"]["pretrade_review"]
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", review["status"])
        self.assertEqual(8994.5, review["orders"][1]["cash_before_cny"])
        self.assertEqual(80, review["orders"][1]["dividend_net_receivable_cny"])
        self.assertEqual(10069, review["orders"][1]["stress_nav_cny"])
        source = self.source()
        snapshot = source["pretrade_snapshots"][1]
        snapshot["as_of_utc"] = snapshot["as_of_utc"].replace("01:31", "00:20")
        source["orders"][1]["submitted_at_utc"] = source["orders"][1]["submitted_at_utc"].replace("01:31", "00:21")
        source["pretrade_snapshots_sha256"] = portfolio.digest(source["pretrade_snapshots"])
        review = self.generate()["arms"]["A_BASELINE"]["pretrade_review"]
        self.assertEqual("INPUT_GAPS", review["orders"][1]["status"])
        self.assertIn("未来确认的分红应收", review["orders"][1]["detail"])

    def test_pretrade_cash_after_actual_payment_is_credited_exactly_once(self):
        self.add_second_buy(4)
        review = self.generate()["arms"]["A_BASELINE"]["pretrade_review"]
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", review["status"])
        self.assertEqual(9074.5, review["orders"][1]["cash_before_cny"])
        self.assertEqual(0, review["orders"][1]["dividend_net_receivable_cny"])

    def test_later_unknown_tax_does_not_rewrite_earlier_pretrade_evidence(self):
        self.add_second_buy(1)
        for source in self.payload["arms"].values():
            source["dividend_tax_assessments"] = []
        arm = self.generate()["arms"]["A_BASELINE"]
        self.assertEqual("DIVIDEND_TAX_UNRESOLVED", arm["status"])
        review = arm["pretrade_review"]
        self.assertEqual(2, review["expected_buy_orders"])
        self.assertEqual("CHECKED_DECLARATIONS_ONLY", review["orders"][0]["status"])
        self.assertEqual("INPUT_GAPS", review["orders"][1]["status"])
        self.assertIn("税额未知", review["orders"][1]["detail"])
        self.assertIsNone(arm["risk"]["total_return_pct"])

    def test_missing_collection_flag_old_policy_and_source_publication_remain_fail_closed(self):
        self.source()["dividend_records_complete"] = False
        self.assertIn("DIVIDEND_RECORDS_INCOMPLETE", self.generate()["arms"]["A_BASELINE"]["blocking_reasons"])
        self.source()["dividend_records_complete"] = True
        self.evidence["execution"]["portfolio_ledger"]["corporate_action_policy"] = "REJECT_ACTION_WINDOWS"
        self.assertIn("CORPORATE_ACTION_WINDOW_UNSUPPORTED", self.generate()["arms"]["A_BASELINE"]["blocking_reasons"])
        enable(self.evidence)
        self.source()["dividend_tax_assessments"][0]["known_at_utc"] = self.dates[-1] + "T07:01:00Z"
        reseal(self.payload)
        self.evidence["execution"]["portfolio_source_audit"] = audit_fixture.policy()
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        review = source_audit.audit(self.spec, self.evidence, self.payload, self.dates)
        self.assertIn("DECLARED_TIME_INVALID", {row["code"] for row in review["components"]["arms.A_BASELINE"]["issues"]})


class RegisteredDividendsTest(unittest.TestCase):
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

    def test_pipeline_preserves_all_windows_dividend_evidence_without_adopting(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output, inputs = self.fixture.root / "runs", self.inputs(spec, evidence)
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        self.assertEqual(5, len(report["scopes"]))
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        for window in report["scopes"].values():
            arm = window["report"]["arms"]["A_BASELINE"]
            self.assertEqual(80, arm["dividend_book"]["cash_settlements"][0]["net_cny"])
            self.assertAlmostEqual(-.255, arm["risk"]["total_return_pct"])
        self.assertIn("research_dividends.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_remove_corporate_action_policy_after_viewing(self):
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
