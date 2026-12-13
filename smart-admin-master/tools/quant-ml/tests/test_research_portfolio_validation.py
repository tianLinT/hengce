import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_industry_benchmark as benchmark
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_portfolio_validation as validation
import test_research_industry_benchmark as benchmark_fixture
import test_research_portfolio as portfolio_fixture
import test_research_protocol as protocol_fixture


def configure(fixture):
    evidence, spec = fixture.documents, fixture.spec
    spec["benchmark_definition"] = benchmark.DEFINITION
    evidence["execution"]["portfolio_ledger"] = portfolio_fixture.config()
    evidence["execution"]["portfolio_benchmark"] = benchmark_fixture.benchmark_config()
    calendar = evidence["calendar"]["sessions"]
    windows, rows = [], []
    assignments = [("rolling_1", "2024-03-01", 1), ("rolling_2", "2024-04-15", 1), ("rolling_3", "2024-06-03", 1),
                   ("fixed_time_holdout", "2024-07-15", 1), ("independent_security_holdout", "2024-07-15", 2),
                   (None, "2024-09-02", 1)]
    for name, observed, identity in assignments:
        start = calendar.index(observed)
        dates = calendar[start:start + 21]
        row = {"security_id": identity, "partition": "final_holdout", "observation_date": observed,
               "input_cutoff": observed, "bar_dates": dates, "entry_date": dates[1], "label_dates": {str(h): dates[h] for h in (5, 10, 20)}}
        rows.append(row)
        if name:
            windows.append({"name": name, "partition": "final_holdout", "start_date": observed, "end_date": observed,
                            "label_end": dates[-1], "security_ids": [identity]})
    evidence["observations"]["rows"] = [row for row in evidence["observations"]["rows"] if row["partition"] != "final_holdout"] + rows
    evidence["universe"]["securities"].append({"security_id": 2, "listed_date": "2000-01-01", "delisted_date": None})
    evidence["universe"]["status_evidence"].append(dict(evidence["universe"]["status_evidence"][0], security_id=2))
    evidence["execution"]["portfolio_validation"] = {"window_policy": "PURGED_NONOVERLAPPING_WITH_SECURITY_HOLDOUT",
                                                     "initial_book_policy": "EMPTY_RESET_PER_SCOPE", "scopes": windows}
    fixture.save_document("universe")
    fixture.save_document("observations")
    fixture.save_document("execution")


def payload(spec, evidence):
    inputs = {}
    for window in evidence["execution"]["portfolio_validation"]["scopes"]:
        selected = [row for row in evidence["observations"]["rows"] if row["partition"] == window["partition"]
                    and row["observation_date"] == window["start_date"] and row["security_id"] in window["security_ids"]]
        view = dict(evidence, observations={"rows": selected})
        source = portfolio_fixture.fixture_payload(spec, view)
        identity = window["security_ids"][0]
        source["scope_name"] = window["name"]
        for row in source["market"]["rows"]:
            row["security_id"] = identity
        source["corporate_actions"]["coverage"]["security_ids"] = [identity]
        for arm in source["arms"].values():
            arm["scope_sha256"] = portfolio.digest(window)
            for row in arm["orders"] + arm["opportunities"]:
                row["security_id"] = identity
        portfolio_fixture.reseal(source)
        benchmark_fixture.attach_source(source, evidence)
        inputs[window["name"]] = source
    return {"attempt_number": 1, "scope_inputs": inputs}


class ResearchPortfolioValidationTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        configure(self.fixture)
        self.spec, self.evidence = self.fixture.spec, self.fixture.documents
        self.payload = payload(self.spec, self.evidence)

    def generate(self):
        return validation.generate(self.spec, self.evidence, self.payload)

    def test_all_registered_scopes_and_unassigned_observations_are_retained_without_promotion(self):
        report = self.generate()
        self.assertEqual(5, len(report["scopes"]))
        self.assertEqual(1, len(report["unassigned_frozen_observations"]))
        self.assertTrue(all(row["support_status"] == "INSUFFICIENT_SUPPORT" for row in report["scopes"].values()))
        self.assertTrue(all(arm["decision"] == "NOT_ADOPTED" for arm in report["arms"].values()))
        self.assertTrue(all("ADOPTION_INTERVAL_ASSUMPTIONS_AND_MULTIPLICITY_NOT_VALIDATED" in arm["reasons"] for arm in report["arms"].values()))
        self.assertTrue(all(scope["paired_date_blocks"]["status"] == "NOT_CONFIGURED" for scope in report["scopes"].values()))
        self.assertTrue(any("POINT_ESTIMATE_BELOW_TARGET" in reason for reason in report["arms"]["B_CALIBRATION_EV"]["reasons"]))
        self.assertFalse(report["eligible_for_adoption"])

    def test_cannot_drop_an_unfavorable_scope_or_use_it_via_single_scope_entry(self):
        del self.payload["scope_inputs"]["fixed_time_holdout"]
        with self.assertRaisesRegex(ValueError, "全部冻结窗口"):
            self.generate()
        source = self.payload["scope_inputs"]["rolling_1"]
        with self.assertRaisesRegex(ValueError, "多窗口验证入口"):
            portfolio.generate(self.spec, self.evidence, source)

    def test_unfilled_stock_support_does_not_hide_behind_full_frozen_cohort(self):
        for source in self.payload["scope_inputs"].values():
            arm = source["arms"]["B_CALIBRATION_EV"]
            arm["orders"] = []
            arm["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_NOT_SELECTED")
            portfolio_fixture.reseal(source)
        report = self.generate()
        for scope in report["scopes"].values():
            self.assertEqual(1, scope["support"]["events"])
            self.assertEqual(0, scope["filled_support"]["B_CALIBRATION_EV"]["events"])
        self.assertTrue(any("INSUFFICIENT_FILLED_SUPPORT" in reason for reason in report["arms"]["B_CALIBRATION_EV"]["reasons"]))

    def test_label_overlap_and_reusing_independent_stocks_are_rejected(self):
        windows = self.evidence["execution"]["portfolio_validation"]["scopes"]
        old_start = windows[1]["start_date"]
        windows[1]["start_date"] = windows[0]["label_end"]
        with self.assertRaisesRegex(ValueError, "标签重叠"):
            self.generate()
        windows[1]["start_date"] = old_start
        windows[-1]["security_ids"] = [1]
        with self.assertRaisesRegex(ValueError, "独立标的"):
            self.generate()

    def test_cannot_forge_shorter_label_end_or_swap_scope_binding(self):
        window = self.evidence["execution"]["portfolio_validation"]["scopes"][0]
        window["label_end"] = self.payload["scope_inputs"]["rolling_1"]["market"]["rows"][2]["date"]
        with self.assertRaisesRegex(ValueError, "标签/标的范围"):
            self.generate()

    def test_scope_receipts_must_bind_frozen_scope_hash(self):
        self.payload["scope_inputs"]["rolling_1"]["arms"]["B_CALIBRATION_EV"]["scope_sha256"] = "0" * 64
        with self.assertRaisesRegex(ValueError, "冻结窗口"):
            self.generate()

    def test_overlapping_dates_cannot_use_conflicting_industry_series(self):
        source = self.payload["scope_inputs"]["independent_security_holdout"]["industry_benchmark"]
        source["rows"][0]["level"] += .1
        source["rows_sha256"] = portfolio.digest(source["rows"])
        with self.assertRaisesRegex(ValueError, "冲突的同日行业指数"):
            self.generate()

    def test_actual_and_simulated_execution_cannot_be_mixed_between_windows(self):
        config = self.evidence["execution"]["portfolio_ledger"]
        config.update(slippage_treatment="ALREADY_IN_RECEIPT_PRICES", additional_buy_slippage_pct=0, additional_sell_slippage_pct=0)
        for name, source in self.payload["scope_inputs"].items():
            for arm in source["arms"].values():
                arm.update(slippage_treatment="ALREADY_IN_RECEIPT_PRICES", basis="ACTUAL_RECEIPT" if name == "rolling_2" else "AUDITED_SIMULATION_RECEIPT")
                for order in arm["orders"]:
                    order["additional_slippage_cny"] = 0
            portfolio_fixture.reseal(source)
        with self.assertRaisesRegex(ValueError, "不同窗口不能混用"):
            self.generate()

    def test_pipeline_registers_all_windows_in_one_reserved_attempt_and_reuses_it(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        source = payload(spec, evidence)
        output = self.fixture.root / "runs"
        target = pipeline.run(bundle, "build-portfolio-validation", source, output)
        self.assertEqual(target, pipeline.run(bundle, "build-portfolio-validation", source, output))
        report = pipeline.verify_record(target)["result"]
        self.assertEqual(5, len(report["scopes"]))
        self.assertEqual(1, report["attempt_number"])
        self.assertFalse(report["eligible_for_adoption"])

    def test_same_final_holdout_cannot_change_benchmark_or_windows_after_viewing(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", payload(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_benchmark"]["weights"][0]["weight_pct"] = 30
        self.fixture.save_document("execution")
        replacement = self.fixture.register()
        changed_spec, changed_evidence = pipeline.context(replacement)
        changed_payload = payload(changed_spec, changed_evidence)
        changed_payload["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(replacement, "build-portfolio-validation", changed_payload, output)


if __name__ == "__main__":
    unittest.main()
