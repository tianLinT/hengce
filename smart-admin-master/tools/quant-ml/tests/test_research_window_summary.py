"""Synthetic all-window diagnostics. No real superiority, independence or confidence claims."""

import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_window_summary as summary
import research_pipeline as pipeline
import research_adoption as adoption
import test_research_adoption as adoption_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_protocol as protocol_fixture


def policy():
    return {"schema_version": "hengce.quant.paired-window-summary-policy.v1", "scope_policy": "ALL_REGISTERED_WINDOWS_NO_SELECTION",
            "metric_basis": "FROZEN_SPEC_LIMITS_AND_COMMON_INDUSTRY_BASKET", "aggregation": "NO_POOLING_OR_AVERAGING",
            "support_policy": "REPORT_FROZEN_AND_BOTH_FILLED_AND_UNIQUE", "decision_policy": "ALWAYS_NOT_ADOPTED_DIAGNOSTIC_ONLY"}


def synthetic():
    spec, _ = adoption_fixture.fixture()
    evidence = {"execution": {"portfolio_validation": {summary.KEY: policy()}}}
    results, sources = {}, {}
    names = ("rolling_1", "rolling_2", "rolling_3", "fixed_time_holdout", "independent_security_holdout")
    for index, name in enumerate(names):
        year = 2020 + min(index, 3)
        ids = list(range(11, 21)) if index == 4 else list(range(1, 11))
        keys = {(security, "%d-%02d-02" % (year, month)) for month in range(1, 6) for security in ids}
        sources[name] = {"arms": {arm: {"opportunities": [{"security_id": key[0], "observation_date": key[1], "status": "FILLED"} for key in sorted(keys)]} for arm in summary.ARMS}}
        results[name] = {"scope": {"security_ids": ids, "start_date": "%d-01-02" % year, "end_date": "%d-05-02" % year},
            "support": summary.counts(keys), "filled_support": {arm: summary.counts(keys) for arm in summary.ARMS},
            "report": {"sessions": ["%d-%02d-02" % (year, month) for month in range(1, 7)],
                "arms": {arm: {"status": "COMPLETE_DESCRIPTIVE_ONLY"} for arm in summary.ARMS},
                "industry_benchmark": {"status": "COMPLETE_DESCRIPTIVE_ONLY"},
                "comparisons": {arm: {"status": "DESCRIPTIVE_ONLY", "fixed_industry_basket_excess_delta_pp": 1,
                    "net_return_delta_pp": 1, "drawdown_worsening_pp": 0, "tail_loss_worsening_pp": 0,
                    "gross_turnover_delta_pp": 0, "filled_coverage_delta_pp": 0, "tail_status": "DESCRIPTIVE_ONLY"} for arm in summary.ARMS[1:]}},
            "paired_date_blocks": {"status": "CONDITIONAL_PATH_DIAGNOSTIC_ONLY", "adoption_interval_validated": False,
                "comparisons": {arm: {"conditional_percentile_interval_pp": [.6, 1.4]} for arm in summary.ARMS[1:]}}}
    return spec, evidence, results, sources


class WindowSummaryTest(unittest.TestCase):
    def setUp(self):
        self.spec, self.evidence, self.results, self.sources = synthetic()

    def generate(self):
        return summary.generate(self.spec, self.evidence, self.results, self.sources)

    def arm(self, name="B_CALIBRATION_EV"):
        return self.generate()["arms"][name]

    def comparison(self, window="rolling_1", arm="B_CALIBRATION_EV"):
        return self.results[window]["report"]["comparisons"][arm]

    def point(self, window, value, arm="B_CALIBRATION_EV"):
        self.comparison(window, arm).update(fixed_industry_basket_excess_delta_pp=value, net_return_delta_pp=value)

    def refresh_support(self, window):
        for arm, source in self.sources[window]["arms"].items():
            filled = {(row["security_id"], row["observation_date"]) for row in source["opportunities"] if row["status"] == "FILLED"}
            self.results[window]["filled_support"][arm] = summary.counts(filled)

    def test_all_point_constraints_and_conditional_intervals_still_never_allow_adoption(self):
        report = self.generate()
        arm = report["arms"]["B_CALIBRATION_EV"]
        self.assertTrue(arm["all_window_point_constraints_met"])
        self.assertTrue(arm["all_window_support_constraints_met"])
        self.assertEqual("NOT_ADOPTED", arm["decision"])
        self.assertFalse(report["adoption_interval_validated"])
        interval = arm["windows"]["rolling_1"]["conditional_interval"]
        self.assertEqual("CONDITIONAL_ONLY_NOT_ADOPTION", interval["status"])
        self.assertFalse(interval["used_as_excess_delta_lower_pp"])
        self.assertFalse(report["formal_allowed"])
        self.assertFalse(report["buy_allowed"])
        classified = adoption.classify(self.spec, report)
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in classified["arms"].values()))

    def test_one_bad_holdout_cannot_hide_behind_large_positive_windows(self):
        for name in self.results:
            self.point(name, 10)
        self.point("fixed_time_holdout", -1)
        arm = self.arm()
        self.assertFalse(arm["all_window_point_constraints_met"])
        self.assertEqual("POINT_WORSE", arm["windows"]["fixed_time_holdout"]["point_improvement_label"])
        self.assertEqual(-1, arm["observed_ranges_pp"]["excess_delta_pp"]["min"])
        self.assertTrue(any("fixed_time_holdout:POINT:excess_delta_pp:FAILED" == row for row in arm["reasons"]))
        self.assertNotIn("mean_excess_delta_pp", arm)

    def test_improvement_threshold_is_inclusive_without_changing_frozen_value(self):
        self.point("rolling_1", .5)
        self.assertEqual("MET", self.arm()["windows"]["rolling_1"]["checks"]["excess_delta_pp"]["status"])
        self.point("rolling_1", .4999)
        self.assertEqual("POINT_BELOW_TARGET", self.arm()["windows"]["rolling_1"]["point_improvement_label"])

    def test_every_risk_limit_is_checked_against_original_protocol(self):
        for field, metric in (("drawdown_worsening_pp", "drawdown_worsening_pp"), ("tail_loss_worsening_pp", "tail_loss_worsening_pp"),
                              ("gross_turnover_delta_pp", "turnover_increase_pp")):
            self.comparison()[field] = .01
            row = self.arm()["windows"]["rolling_1"]["checks"][metric]
            self.assertEqual("FAILED", row["status"])
            self.assertEqual(0, row["limit"])
            self.comparison()[field] = -.01
            self.assertEqual("MET", self.arm()["windows"]["rolling_1"]["checks"][metric]["status"])
            self.comparison()[field] = 0

    def test_coverage_drop_has_correct_sign_and_growing_coverage_is_not_a_drop(self):
        source = self.sources["rolling_1"]["arms"]
        for row in source["B_CALIBRATION_EV"]["opportunities"][:5]:
            row["status"] = "NOT_SELECTED"
        self.refresh_support("rolling_1")
        self.comparison()["filled_coverage_delta_pp"] = -10
        row = self.arm()["windows"]["rolling_1"]["checks"]["coverage_drop_pp"]
        self.assertEqual(10, row["value"])
        self.assertEqual("FAILED", row["status"])
        for row in source["B_CALIBRATION_EV"]["opportunities"]:
            row["status"] = "FILLED"
        for row in source["A_BASELINE"]["opportunities"][:5]:
            row["status"] = "NOT_SELECTED"
        self.refresh_support("rolling_1")
        self.comparison()["filled_coverage_delta_pp"] = 10
        row = self.arm()["windows"]["rolling_1"]["checks"]["coverage_drop_pp"]
        self.assertEqual(-10, row["value"])
        self.assertEqual("MET", row["status"])

    def test_missing_metric_keeps_full_window_and_hides_its_whole_range(self):
        self.comparison()["tail_status"] = "INSUFFICIENT_OR_INCOMPLETE"
        arm = self.arm()
        self.assertIsNone(arm["all_window_point_constraints_met"])
        self.assertEqual(5, len(arm["windows"]))
        self.assertIsNone(arm["observed_ranges_pp"]["tail_loss_worsening_pp"]["min"])
        self.assertEqual(4, arm["observed_ranges_pp"]["tail_loss_worsening_pp"]["complete_windows"])
        self.assertEqual(1, arm["observed_ranges_pp"]["excess_delta_pp"]["min"])

    def test_known_failure_is_not_erased_by_another_unknown_metric(self):
        self.comparison()["tail_status"] = "INSUFFICIENT_OR_INCOMPLETE"
        self.comparison()["drawdown_worsening_pp"] = .1
        arm = self.arm()
        self.assertFalse(arm["all_window_point_constraints_met"])
        self.assertEqual("FAILURES_AND_GAPS", arm["windows"]["rolling_1"]["status"])

    def test_incomplete_account_or_benchmark_cannot_keep_stale_favorable_excess(self):
        self.results["rolling_1"]["report"]["arms"]["B_CALIBRATION_EV"]["status"] = "INCOMPLETE"
        row = self.arm()["windows"]["rolling_1"]
        self.assertTrue(all(item["status"] == "MISSING" for item in row["checks"].values()))
        self.results["rolling_1"]["report"]["arms"]["B_CALIBRATION_EV"]["status"] = "COMPLETE_DESCRIPTIVE_ONLY"
        self.results["rolling_1"]["report"]["industry_benchmark"]["status"] = "BENCHMARK_LEVELS_INCOMPLETE"
        self.assertIsNone(self.arm()["windows"]["rolling_1"]["checks"]["excess_delta_pp"]["value"])

    def test_common_benchmark_excess_delta_must_match_paired_net_delta(self):
        self.comparison()["net_return_delta_pp"] = -1
        row = self.arm()["windows"]["rolling_1"]
        self.assertFalse(row["paired_excess_delta_consistent"])
        self.assertEqual("UNKNOWN", row["point_improvement_label"])
        self.comparison()["net_return_delta_pp"] = None
        row = self.arm()["windows"]["rolling_1"]
        self.assertIsNone(row["paired_excess_delta_consistent"])
        self.assertEqual("UNKNOWN", row["point_improvement_label"])

    def test_cached_coverage_delta_must_match_actual_opportunity_outcomes(self):
        self.comparison()["filled_coverage_delta_pp"] = 10
        row = self.arm()["windows"]["rolling_1"]
        self.assertFalse(row["coverage_delta_consistent"])
        self.assertEqual("MISSING", row["checks"]["coverage_drop_pp"]["status"])

    def test_false_numeric_values_are_unknown_and_nonfinite_input_cannot_be_sealed(self):
        self.comparison()["drawdown_worsening_pp"] = True
        self.assertEqual("MISSING", self.arm()["windows"]["rolling_1"]["checks"]["drawdown_worsening_pp"]["status"])
        self.comparison()["drawdown_worsening_pp"] = float("nan")
        with self.assertRaises(ValueError):
            self.generate()

    def test_drop_unfavorable_or_add_unregistered_window_is_rejected(self):
        del self.results["fixed_time_holdout"]
        with self.assertRaisesRegex(ValueError, "全部预注册窗口"):
            self.generate()

    def test_mapping_order_does_not_change_required_order_or_hashes(self):
        first = self.generate()
        self.results = dict(reversed(list(self.results.items())))
        self.sources = dict(reversed(list(self.sources.items())))
        self.assertEqual(first, self.generate())

    def test_window_return_horizons_are_reported_without_pooling(self):
        self.results["rolling_2"]["report"]["sessions"] += ["2021-07-02"]
        arm = self.arm()
        self.assertEqual(6, arm["windows"]["rolling_2"]["return_days"])
        self.assertEqual(5, arm["windows"]["rolling_1"]["return_days"])
        self.assertNotIn("pooled_return", arm)
        self.assertNotIn("joint_confidence_interval", arm)

    def test_overlap_and_unique_support_do_not_count_five_windows_as_independent_samples(self):
        report = self.generate()
        self.assertEqual(25, report["scope_return_days"])
        self.assertEqual(20, report["unique_calendar_return_days"])
        pair = next(row for row in report["overlaps"] if row["left"] == "fixed_time_holdout" and row["right"] == "independent_security_holdout")
        self.assertEqual(5, pair["shared_return_dates"])
        self.assertEqual(0, pair["shared_securities"])
        self.assertEqual(5, pair["shared_observation_months"])
        arm = report["arms"]["B_CALIBRATION_EV"]
        self.assertEqual(20, arm["unique_support"]["frozen"]["securities"])
        self.assertEqual(250, arm["unique_support"]["frozen"]["events"])
        self.assertFalse(arm["unique_support_is_independent_sample_size"])

    def test_common_filled_intersection_is_reported_without_filtering_full_universe(self):
        for index, (a, b) in enumerate(zip(self.sources["rolling_1"]["arms"]["A_BASELINE"]["opportunities"],
                                           self.sources["rolling_1"]["arms"]["B_CALIBRATION_EV"]["opportunities"])):
            (a if index % 2 else b)["status"] = "NOT_SELECTED"
        self.refresh_support("rolling_1")
        row = self.arm()["windows"]["rolling_1"]["paired_support"]
        self.assertEqual(0, row["common_filled"]["events"])
        self.assertEqual(25, row["baseline_only_filled"]["events"])
        self.assertEqual(25, row["candidate_only_filled"]["events"])
        self.assertEqual(50, row["checks"]["frozen_events"]["value"])
        self.assertFalse(row["common_fill_only_comparison_used"])

    def test_unknown_outcomes_and_low_filled_support_block_support_even_with_positive_points(self):
        for row in self.sources["rolling_1"]["arms"]["B_CALIBRATION_EV"]["opportunities"]:
            row["status"] = "UNKNOWN"
        self.refresh_support("rolling_1")
        self.spec["max_coverage_drop_pp"] = 100
        self.comparison()["filled_coverage_delta_pp"] = -100
        arm = self.arm()
        self.assertTrue(arm["all_window_point_constraints_met"])
        self.assertFalse(arm["all_window_support_constraints_met"])
        row = arm["windows"]["rolling_1"]["paired_support"]
        self.assertEqual(50, row["unresolved_pair"]["events"])
        self.assertEqual("FAILED", row["checks"]["candidate_filled_events"]["status"])

    def test_missing_duplicate_or_wrong_cohort_support_never_becomes_zero(self):
        rows = self.sources["rolling_1"]["arms"]["B_CALIBRATION_EV"]["opportunities"]
        original = copy.deepcopy(rows)
        for changed in (rows[:-1], rows + rows[:1], [dict(row, security_id=999) for row in rows]):
            self.sources["rolling_1"]["arms"]["B_CALIBRATION_EV"]["opportunities"] = changed
            arm = self.arm()
            self.assertIsNone(arm["unique_support"])
            self.assertIsNone(arm["all_window_support_constraints_met"])
            self.assertEqual("SUPPORT_INPUT_GAPS", arm["windows"]["rolling_1"]["support_status"])
        self.sources["rolling_1"]["arms"]["B_CALIBRATION_EV"]["opportunities"] = original

    def test_changed_cohort_with_same_counts_cannot_move_outside_scope(self):
        for arm in ("A_BASELINE", "B_CALIBRATION_EV"):
            for row in self.sources["rolling_1"]["arms"][arm]["opportunities"]:
                row["security_id"] += 100
        self.assertEqual("SUPPORT_INPUT_GAPS", self.arm()["windows"]["rolling_1"]["support_status"])

    def test_combination_cannot_hide_failed_single_component(self):
        self.comparison(arm="B_CALIBRATION_EV")["drawdown_worsening_pp"] = .1
        combined = self.arm("D_COMBINED")
        self.assertTrue(combined["all_window_point_constraints_met"])
        self.assertEqual(["B_CALIBRATION_EV"], combined["components_not_point_supported"])
        self.assertIn("COMPONENT_POINT_CONSTRAINTS_OR_SUPPORT_NOT_MET", combined["reasons"])

    def test_invalid_conditional_interval_is_not_used_as_adoption_bound(self):
        row = self.results["rolling_1"]["paired_date_blocks"]["comparisons"]["B_CALIBRATION_EV"]
        for value in ([2, 1], [True, 2], None):
            row["conditional_percentile_interval_pp"] = value
            interval = self.arm()["windows"]["rolling_1"]["conditional_interval"]
            self.assertEqual("INVALID_CONDITIONAL_INTERVAL", interval["status"])
            self.assertIsNone(interval["conditional_percentile_interval_pp"])
            self.assertFalse(interval["adoption_interval_validated"])

    def test_optional_policy_and_no_posthoc_threshold_override(self):
        del self.evidence["execution"]["portfolio_validation"][summary.KEY]
        self.assertEqual("NOT_CONFIGURED", self.generate()["status"])
        self.evidence["execution"]["portfolio_validation"][summary.KEY] = dict(policy(), min_excess_improvement_pp=0)
        with self.assertRaises(ValueError):
            self.generate()

    def test_input_reports_and_sources_are_not_mutated_and_hashes_bind_full_contents(self):
        before = copy.deepcopy((self.results, self.sources))
        first = self.generate()
        self.assertEqual(before, (self.results, self.sources))
        self.results["rolling_1"]["report"]["unrelated_declared_note"] = "SYNTHETIC_CHANGED_CONTENT"
        changed = self.generate()
        self.assertNotEqual(first["arms"]["B_CALIBRATION_EV"]["windows"]["rolling_1"]["scope_report_sha256"],
                            changed["arms"]["B_CALIBRATION_EV"]["windows"]["rolling_1"]["scope_report_sha256"])


class RegisteredWindowSummaryTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        windows_fixture.configure(self.fixture)
        self.fixture.documents["execution"]["portfolio_validation"][summary.KEY] = policy()
        self.fixture.save_document("execution")

    def test_actual_generated_windows_keep_tail_and_small_sample_gaps(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs, output = windows_fixture.payload(spec, evidence), self.fixture.root / "runs"
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        row = report["paired_window_summary"]["arms"]["B_CALIBRATION_EV"]
        self.assertFalse(row["all_window_support_constraints_met"])
        self.assertEqual(5, row["unique_support"]["frozen"]["events"])
        self.assertEqual(2, row["unique_support"]["frozen"]["securities"])
        self.assertEqual(100, report["paired_window_summary"]["scope_return_days"])
        self.assertEqual(80, report["paired_window_summary"]["unique_calendar_return_days"])
        self.assertIsNone(row["observed_ranges_pp"]["tail_loss_worsening_pp"]["min"])
        self.assertTrue(any("PAIRED_WINDOW_SUMMARY:rolling_1:POINT:tail_loss_worsening_pp:MISSING" == reason for reason in report["arms"]["B_CALIBRATION_EV"]["reasons"]))
        self.assertTrue(all(arm["decision"] == "NOT_ADOPTED" for arm in report["arms"].values()))
        self.assertIn("research_window_summary.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_remove_window_summary_after_viewing(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", windows_fixture.payload(spec, evidence), output)
        del self.fixture.documents["execution"]["portfolio_validation"][summary.KEY]
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = windows_fixture.payload(spec, evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)

    def test_generated_positive_return_improvement_still_reports_actual_risk_and_turnover_failure(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs = windows_fixture.payload(spec, evidence)
        source = inputs["scope_inputs"]["rolling_1"]
        buy, sell = source["arms"]["B_CALIBRATION_EV"]["orders"]
        buy.update(quantity=200, additional_slippage_cny=1)
        sell.update(quantity=200, additional_slippage_cny=1.1, fees_cny={"commission": 5, "sell_tax": 2.2})
        sell["allocations"][0]["quantity"] = 200
        windows_fixture.portfolio_fixture.reseal(source)
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, self.fixture.root / "runs")
        report = pipeline.verify_record(path)["result"]
        row = report["paired_window_summary"]["arms"]["B_CALIBRATION_EV"]["windows"]["rolling_1"]
        self.assertEqual("MET", row["checks"]["excess_delta_pp"]["status"])
        self.assertEqual("FAILED", row["checks"]["drawdown_worsening_pp"]["status"])
        self.assertEqual("FAILED", row["checks"]["turnover_increase_pp"]["status"])
        self.assertEqual("FAILURES_AND_GAPS", row["status"])
        self.assertIn("PAIRED_WINDOW_SUMMARY:rolling_1:POINT:drawdown_worsening_pp:FAILED", report["arms"]["B_CALIBRATION_EV"]["reasons"])


if __name__ == "__main__":
    unittest.main()
