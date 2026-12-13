"""Synthetic exposure accounting; residuals and linked values never prove selection or timing."""

import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_industry_attribution as attribution
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_source_audit as source_audit
import test_research_industry_benchmark as benchmark_fixture
import test_research_cash_flows as flow_fixture
import test_research_portfolio as fixture
import test_research_portfolio_validation as windows_fixture
import test_research_protocol as protocol_fixture
import test_research_source_audit as audit_fixture
import test_research_mixed_corporate as mixed_fixture


def policy():
    return {"schema_version": "hengce.quant.industry-attribution-policy.v1", "method": "PRIOR_CLOSE_EXPOSURE_GEOMETRIC_DIFFERENCE",
            "exposure_basis": "ACTUAL_SHARES_PLUS_EXPLICIT_PENDING_BONUS", "cash_return_policy": "ZERO",
            "residual_policy": "NET_RESIDUAL_INCLUDES_TRADING_TAX_FEES_NOT_ALPHA", "classification_policy": "EFFECTIVE_AND_KNOWN_AT_PRIOR_CLOSE",
            "linking_policy": "PORTFOLIO_PREFIX_BENCHMARK_SUFFIX", "max_rows": 30000}


def attach_source(payload):
    source = payload["industry_benchmark"]
    dates = sorted({row["date"] for row in source["rows"]})
    ids = payload["corporate_actions"]["coverage"]["security_ids"]
    source["classification_coverage"] = {"security_ids": ids, "start_date": dates[0], "end_date": dates[-2], "complete": True}
    source["industry_classifications"] = [{"classification_id": "CLASS-" + str(identity), "security_id": identity,
        "industry_id": "TEST_INDUSTRY", "effective_start_date": "2000-01-01", "effective_end_date": None,
        "known_at_utc": "2020-01-01T00:00:00Z", "source_reference": "SYNTHETIC_POINT_IN_TIME_CLASSIFICATION"} for identity in ids]
    reseal(payload)


def reseal(payload):
    for key in ("classification_coverage", "industry_classifications"):
        source = payload["industry_benchmark"]
        source[key + "_sha256"] = portfolio.digest(source[key])


class IndustryAttributionTest(unittest.TestCase):
    def setUp(self):
        self.base = benchmark_fixture.ResearchIndustryBenchmarkTest()
        self.base.setUp()
        self.addCleanup(self.base.doCleanups)
        self.spec, self.evidence, self.payload = self.base.spec, self.base.evidence, self.base.payload
        self.evidence["execution"][attribution.KEY] = policy()
        self.base.fixture.save_document("execution")
        for source in self.payload["arms"].values():
            source["protocol_sha256"] = portfolio.digest(self.spec)
            source["execution_rules_sha256"] = self.spec["evidence"]["execution"]["sha256"]
        attach_source(self.payload)
        self.dates = sorted({row["date"] for row in self.payload["industry_benchmark"]["rows"]})

    def generate(self):
        reseal(self.payload)
        return self.base.generate()

    def arm(self):
        return self.generate()["arms"]["A_BASELINE"]["industry_attribution"]

    def tracking(self):
        for source in self.payload["arms"].values():
            source["orders"] = source["orders"][:1]
        for row in self.payload["market"]["rows"]:
            row["close"] = 10 if row["date"] <= self.dates[1] else 11
        for row in self.payload["industry_benchmark"]["rows"]:
            row["level"] = 100 if row["date"] <= self.dates[1] else 110

    def test_passive_industry_tracking_is_exposure_and_cost_residual_not_selection_alpha(self):
        self.tracking()
        report = self.generate()
        arm = report["arms"]["A_BASELINE"]["industry_attribution"]
        self.assertEqual(attribution.STATUS, arm["status"])
        self.assertAlmostEqual(-3.055, arm["net_minus_gross_basket_pp"])
        self.assertAlmostEqual(-2.9978, arm["totals_pp"]["capital_deployment_pp"])
        self.assertAlmostEqual(-.0572, arm["totals_pp"]["net_residual_pp"])
        self.assertAlmostEqual(0, arm["totals_pp"]["industry_mix_pp"])
        self.assertAlmostEqual(0, arm["daily"][1]["daily_contributions_pp"]["net_residual_pp"])
        self.assertFalse(arm["industry_neutral_alpha_estimated"])
        self.assertFalse(arm["causal_timing_estimated"])
        self.assertFalse(report["eligible_for_adoption"])

    def test_multiday_linked_components_match_original_excess_not_sum_of_daily_percentages(self):
        arm = self.arm()
        self.assertAlmostEqual(-3.1215, sum(arm["totals_pp"].values()))
        self.assertAlmostEqual(-3.1215, arm["net_minus_gross_basket_pp"])
        naive = sum(row["portfolio_return_pct"] - row["benchmark_return_pct"] for row in arm["daily"])
        self.assertGreater(abs(naive - arm["net_minus_gross_basket_pp"]), .001)
        self.assertLess(abs(arm["reconciliation_error_pp"]), 1e-10)

    def test_sector_mix_and_capital_deployment_have_separate_effects(self):
        self.tracking()
        config = self.evidence["execution"]["portfolio_benchmark"]
        config["weights"].append({"industry_id": "ENERGY", "weight_pct": 20})
        source = self.payload["industry_benchmark"]
        source["weights"] = copy.deepcopy(config["weights"])
        source["rows"] += [{"industry_id": "ENERGY", "date": date, "level": 100 if date <= self.dates[1] else 90} for date in self.dates]
        arm = self.arm()
        self.assertGreater(arm["totals_pp"]["industry_mix_pp"], 0)
        self.assertLess(arm["totals_pp"]["capital_deployment_pp"], 0)
        self.assertAlmostEqual(-1.055, arm["net_minus_gross_basket_pp"])
        self.assertAlmostEqual(arm["totals_pp"]["industry_mix_pp"], sum(arm["industry_mix_totals_pp"].values()))

    def test_benchmark_buy_and_hold_weights_drift_instead_of_daily_rebalance(self):
        self.tracking()
        arm = self.arm()
        self.assertAlmostEqual(40, arm["daily"][1]["benchmark_equity_weight_pct"])
        self.assertAlmostEqual(44 / 104 * 100, arm["daily"][2]["benchmark_equity_weight_pct"])
        self.assertNotEqual(40, arm["daily"][2]["benchmark_equity_weight_pct"])

    def test_all_cash_still_covers_all_industries_and_negative_benchmark_excess(self):
        for source in self.payload["arms"].values():
            source["orders"] = []
            source["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_CASH")
        arm = self.arm()
        self.assertAlmostEqual(-4, arm["net_minus_gross_basket_pp"])
        self.assertAlmostEqual(-4, arm["totals_pp"]["capital_deployment_pp"])
        self.assertEqual(0, arm["totals_pp"]["net_residual_pp"])
        self.assertEqual(0, arm["totals_pp"]["industry_mix_pp"])

    def test_rounded_benchmark_nav_has_explicit_rounding_contribution(self):
        self.evidence["execution"]["portfolio_ledger"]["initial_cash_cny"] = 1
        for source in self.payload["arms"].values():
            source["orders"] = []
            source["opportunities"][0].update(status="NOT_SELECTED", reason="SYNTHETIC_CASH")
        for index, row in enumerate(self.payload["industry_benchmark"]["rows"]):
            row["level"] = 100 + index / 100000
        arm = self.arm()
        self.assertEqual(0, arm["net_minus_gross_basket_pp"])
        self.assertGreater(arm["totals_pp"]["benchmark_rounding_pp"], 0)
        self.assertAlmostEqual(0, sum(arm["totals_pp"].values()))
        self.assertEqual(0, arm["totals_pp"]["net_residual_pp"])

    def test_external_deposit_changes_exposure_denominator_but_is_not_return(self):
        self.tracking()
        flow_fixture.enable(self.evidence)
        flow_fixture.receipts(self.payload, [flow_fixture.flow(self.dates[1])])
        arm = self.arm()
        day = arm["daily"][1]
        self.assertAlmostEqual(1000 / 10994.5 * 100, day["portfolio_equity_weight_pct"])
        self.assertAlmostEqual(100 / 10994.5 * 100, day["portfolio_return_pct"])
        self.assertAlmostEqual(0, day["daily_contributions_pp"]["net_residual_pp"])
        self.assertAlmostEqual(0, arm["reconciliation_error_pp"])

    def test_realized_day_return_never_changes_prior_close_exposure(self):
        self.tracking()
        before = self.arm()["daily"][1]["portfolio_equity_weight_pct"]
        self.payload["market"]["rows"][2]["close"] = 12
        after = self.arm()["daily"][1]["portfolio_equity_weight_pct"]
        self.assertEqual(before, after)

    def test_missing_classification_does_not_forward_fill_or_exclude_unheld_stock(self):
        self.payload["industry_benchmark"]["industry_classifications"] = []
        report = self.generate()
        self.assertEqual("INDUSTRY_ATTRIBUTION_GAPS", report["industry_attribution"]["status"])
        self.assertIsNone(report["comparisons"]["B_CALIBRATION_EV"]["industry_attribution_delta_pp"])
        self.assertAlmostEqual(.8785, report["arms"]["A_BASELINE"]["risk"]["total_return_pct"])
        self.assertNotIn("totals_pp", report["arms"]["A_BASELINE"]["industry_attribution"])

    def test_classification_must_be_known_at_prior_close_not_later_that_evening(self):
        self.payload["industry_benchmark"]["industry_classifications"][0]["known_at_utc"] = self.dates[0] + "T08:00:00Z"
        report = self.arm()
        self.assertEqual("INDUSTRY_ATTRIBUTION_GAPS", report["status"])
        self.assertIn("此前收盘尚不可见", report["issues"][0]["detail"])

    def test_overlapping_classifications_cannot_pick_latest_or_more_favorable_industry(self):
        rows = self.payload["industry_benchmark"]["industry_classifications"]
        rows.append(dict(rows[0], classification_id="OTHER"))
        self.assertIn("归属缺失/重叠", self.arm()["issues"][0]["detail"])

    def test_effective_intervals_are_honored_without_using_future_membership(self):
        row = self.payload["industry_benchmark"]["industry_classifications"][0]
        row["effective_start_date"] = self.dates[1]
        self.assertEqual("INDUSTRY_ATTRIBUTION_GAPS", self.arm()["status"])
        row["effective_start_date"] = "2000-01-01"
        row["effective_end_date"] = self.dates[3]
        self.assertEqual("INDUSTRY_ATTRIBUTION_GAPS", self.arm()["status"])

    def test_visible_classification_change_is_used_only_after_effective_date(self):
        self.tracking()
        config = self.evidence["execution"]["portfolio_benchmark"]
        config["weights"].append({"industry_id": "ENERGY", "weight_pct": 20})
        source = self.payload["industry_benchmark"]
        source["weights"] = copy.deepcopy(config["weights"])
        source["rows"] += [{"industry_id": "ENERGY", "date": date, "level": 100} for date in self.dates]
        original = source["industry_classifications"][0]
        original["effective_end_date"] = self.dates[2]
        source["industry_classifications"].append(dict(original, classification_id="CLASS-NEW", industry_id="ENERGY",
            effective_start_date=self.dates[3], effective_end_date=None, known_at_utc=self.dates[2] + "T06:00:00Z"))
        arm = self.arm()
        old = {row["industry_id"]: row["portfolio_prior_weight_pct"] for row in arm["daily"][2]["industries"]}
        new = {row["industry_id"]: row["portfolio_prior_weight_pct"] for row in arm["daily"][3]["industries"]}
        self.assertGreater(old["TEST_INDUSTRY"], 0)
        self.assertEqual(0, old["ENERGY"])
        self.assertEqual(0, new["TEST_INDUSTRY"])
        self.assertGreater(new["ENERGY"], 0)
        self.assertEqual(["CLASS-NEW"], arm["daily"][3]["classification_ids"])

    def test_missing_index_or_unmatched_industry_cannot_be_zero_return(self):
        self.payload["industry_benchmark"]["industry_classifications"][0]["industry_id"] = "OTHER"
        self.assertIn("共同篮子序列", self.arm()["issues"][0]["detail"])
        self.payload["industry_benchmark"]["industry_classifications"][0]["industry_id"] = "TEST_INDUSTRY"
        self.payload["industry_benchmark"]["rows"].pop()
        self.assertIn("完整共同总收益行业篮子", self.arm()["issues"][0]["detail"])

    def test_source_hash_complete_coverage_and_budget_are_required(self):
        self.payload["industry_benchmark"]["classification_coverage"]["complete"] = False
        self.assertIn("完整覆盖", self.arm()["issues"][0]["detail"])
        self.payload["industry_benchmark"]["classification_coverage"]["complete"] = True
        self.evidence["execution"][attribution.KEY]["max_rows"] = 1
        self.assertIn("冻结预算", self.arm()["issues"][0]["detail"])
        self.evidence["execution"][attribution.KEY]["max_rows"] = 30000
        self.payload["industry_benchmark"]["industry_classifications_sha256"] = "0" * 64
        report = portfolio.generate(self.spec, self.evidence, self.payload)
        self.assertIn("checksum", report["industry_attribution"]["issues"][0]["detail"])

    def test_absent_policy_is_optional_and_invalid_policy_cannot_claim_alpha(self):
        del self.evidence["execution"][attribution.KEY]
        self.assertEqual("NOT_CONFIGURED", self.generate()["industry_attribution"]["status"])
        self.evidence["execution"][attribution.KEY] = dict(policy(), residual_policy="SELECTION_ALPHA")
        with self.assertRaises(ValueError):
            self.generate()
        self.evidence["execution"][attribution.KEY] = dict(policy(), max_rows=True)
        with self.assertRaises(ValueError):
            self.generate()

    def test_incomplete_account_does_not_receive_attribution_totals(self):
        self.tracking()
        self.payload["market"]["rows"] = [row for row in self.payload["market"]["rows"] if row["date"] != self.dates[3]]
        report = self.arm()
        self.assertEqual("INDUSTRY_ATTRIBUTION_GAPS", report["status"])
        self.assertNotIn("totals_pp", report)

    def test_pair_components_reconcile_to_existing_candidate_excess_delta(self):
        source = self.payload["arms"]["B_CALIBRATION_EV"]
        source["orders"] = []
        source["opportunities"][0].update(status="UNFILLED", reason="SYNTHETIC_UNFILLED")
        report = self.generate()
        comparison = report["comparisons"]["B_CALIBRATION_EV"]
        self.assertAlmostEqual(comparison["fixed_industry_basket_excess_delta_pp"], sum(comparison["industry_attribution_delta_pp"].values()))

    def test_classification_archive_cannot_claim_publication_before_known_time(self):
        self.payload["industry_benchmark"]["industry_classifications"][0]["known_at_utc"] = self.dates[-1] + "T08:00:00Z"
        reseal(self.payload)
        self.evidence["execution"]["portfolio_source_audit"] = audit_fixture.policy()
        audit_fixture.manifest(self.spec, self.evidence, self.payload)
        report = source_audit.audit(self.spec, self.evidence, self.payload, self.dates)
        self.assertIn("DECLARED_TIME_INVALID", {row["code"] for row in report["components"]["industry_benchmark"]["issues"]})

    def test_tampered_unit_curve_and_total_return_fail_reconciliation(self):
        report = self.generate()
        report["arms"]["A_BASELINE"]["daily"][2]["performance_nav_cny"] += 1
        result = attribution.attach(self.evidence, self.payload, self.dates, [1], report["arms"], report["comparisons"], report["industry_benchmark"])
        self.assertIn("单位收益", result["arms"]["A_BASELINE"]["issues"][0]["detail"])
        report = self.generate()
        report["arms"]["A_BASELINE"]["risk"]["total_return_pct"] += 1
        result = attribution.attach(self.evidence, self.payload, self.dates, [1], report["arms"], report["comparisons"], report["industry_benchmark"])
        self.assertIn("多日几何链接", result["arms"]["A_BASELINE"]["issues"][0]["detail"])

    def test_output_is_research_only_and_does_not_mutate_input_sources(self):
        before = copy.deepcopy(self.payload)
        report = self.generate()["industry_attribution"]
        self.assertEqual(before, self.payload)
        self.assertTrue(report["linked_values_use_entire_window_and_are_not_features"])
        self.assertFalse(report["eligible_for_adoption"])
        self.assertFalse(report["buy_allowed"])
        self.assertFalse(report["formal_allowed"])


class MixedIndustryAttributionTest(unittest.TestCase):
    def test_pending_bonus_rights_are_included_in_prior_industry_exposure(self):
        base = mixed_fixture.MixedCorporateTest()
        base.setUp()
        self.addCleanup(base.doCleanups)
        base.spec["benchmark_definition"] = benchmark_fixture.benchmark.DEFINITION
        base.evidence["execution"]["portfolio_benchmark"] = benchmark_fixture.benchmark_config()
        base.evidence["execution"][attribution.KEY] = policy()
        base.rebind()
        benchmark_fixture.attach_source(base.payload, base.evidence)
        attach_source(base.payload)
        arm = base.generate()["arms"]["A_BASELINE"]["industry_attribution"]
        self.assertEqual(attribution.STATUS, arm["status"])
        self.assertAlmostEqual(1000 / 10054.5 * 100, arm["daily"][2]["portfolio_equity_weight_pct"])


class RegisteredIndustryAttributionTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        windows_fixture.configure(self.fixture)
        self.fixture.documents["execution"][attribution.KEY] = policy()
        self.fixture.save_document("execution")

    def inputs(self, spec, evidence):
        inputs = windows_fixture.payload(spec, evidence)
        for payload in inputs["scope_inputs"].values():
            attach_source(payload)
        return inputs

    def test_all_windows_seal_attribution_without_promotion(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs, output = self.inputs(spec, evidence), self.fixture.root / "runs"
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, output))
        report = pipeline.verify_record(path)["result"]
        for scope in report["scopes"].values():
            self.assertEqual(attribution.STATUS, scope["report"]["industry_attribution"]["status"])
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        self.assertIn("research_industry_attribution.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_remove_attribution_policy_after_viewing(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", self.inputs(spec, evidence), output)
        del self.fixture.documents["execution"][attribution.KEY]
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = self.inputs(spec, evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)

    def test_classification_gaps_are_explicit_in_multiscope_adoption_reasons(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs = self.inputs(spec, evidence)
        inputs["scope_inputs"]["rolling_1"]["industry_benchmark"]["industry_classifications"] = []
        reseal(inputs["scope_inputs"]["rolling_1"])
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, self.fixture.root / "runs")
        report = pipeline.verify_record(path)["result"]
        self.assertTrue(any("rolling_1:INDUSTRY_ATTRIBUTION:INDUSTRY_ATTRIBUTION_GAPS" in row for row in report["arms"]["B_CALIBRATION_EV"]["reasons"]))

    def test_same_classification_source_identity_cannot_change_across_windows(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs = self.inputs(spec, evidence)
        source = inputs["scope_inputs"]["rolling_2"]
        source["industry_benchmark"]["industry_classifications"][0]["known_at_utc"] = "2021-01-01T00:00:00Z"
        reseal(source)
        with self.assertRaisesRegex(ValueError, "冲突的行业归属身份"):
            windows_fixture.validation.generate(spec, evidence, inputs)
        source["arms"]["D_COMBINED"]["orders"] = []
        source["arms"]["D_COMBINED"]["opportunities"][0].update(status="UNKNOWN", reason="SYNTHETIC_INCOMPLETE")
        fixture.reseal(source)
        with self.assertRaisesRegex(ValueError, "冲突的行业归属身份"):
            windows_fixture.validation.generate(spec, evidence, inputs)


if __name__ == "__main__":
    unittest.main()
