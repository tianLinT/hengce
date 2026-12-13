"""Synthetic accounting paths only. These tests make no claim about a model's performance."""

import datetime
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_pipeline as pipeline
import research_portfolio_uncertainty as uncertainty
import test_research_portfolio_validation as windows_fixture
import test_research_protocol as protocol_fixture


def config():
    return {"method": uncertainty.METHOD, "statistic": uncertainty.STATISTIC, "resamples": 500,
            "block_length_sessions": 20, "seed": 12, "confidence_level": .95,
            "min_return_days": 100, "min_block_equivalents": 5}


def report(returns=None, count=120):
    dates, current = [], datetime.date(2024, 1, 1)
    while len(dates) <= count:
        if current.weekday() < 5:
            dates.append(current.isoformat())
        current += datetime.timedelta(days=1)
    default = [.01 if index % 2 else -.01 for index in range(count)]
    returns = returns or {name: default for name in (*uncertainty.ARMS, "INDUSTRY_BASKET")}
    result = {"sessions": dates, "initial_cash_cny": 10000, "arms": {}}
    for name in (*uncertainty.ARMS, "INDUSTRY_BASKET"):
        field = "gross_benchmark_nav_cny" if name == "INDUSTRY_BASKET" else "nav_cny"
        nav, rows = 10000.0, [{"date": dates[0], field: 10000.0}]
        for date, change in zip(dates[1:], returns[name]):
            nav *= 1 + change
            rows.append({"date": date, field: nav})
        source = {"status": "COMPLETE_DESCRIPTIVE_ONLY", "daily": rows}
        if name == "INDUSTRY_BASKET":
            result["industry_benchmark"] = source
        else:
            result["arms"][name] = source
    return result


class ResearchPortfolioUncertaintyTest(unittest.TestCase):
    def test_common_volatile_paths_have_exact_zero_paired_intervals(self):
        result = uncertainty.analyze(report(), config())
        self.assertEqual("CONDITIONAL_PATH_DIAGNOSTIC_ONLY", result["status"])
        self.assertEqual(500, result["completed_resamples"])
        self.assertEqual(120, result["return_days"])
        self.assertEqual(6, result["block_equivalents_floor"])
        for comparison in result["comparisons"].values():
            self.assertEqual(0, comparison["point_delta_pp"])
            self.assertEqual([0, 0], comparison["conditional_percentile_interval_pp"])
        for arm in result["arm_excess"].values():
            self.assertEqual([0, 0], arm["conditional_percentile_interval_pp"])
        self.assertFalse(result["adoption_interval_validated"])
        self.assertFalse(result["eligible_for_adoption"])

    def test_compounding_statistic_matches_hand_calculation_not_daily_mean(self):
        changes = {name: [0] * 120 for name in (*uncertainty.ARMS, "INDUSTRY_BASKET")}
        changes["B_CALIBRATION_EV"] = [.001] * 120
        result = uncertainty.analyze(report(changes), config())
        expected = (1.001 ** 120 - 1) * 100
        comparison = result["comparisons"]["B_CALIBRATION_EV"]
        self.assertAlmostEqual(expected, comparison["point_delta_pp"], places=9)
        for endpoint in comparison["conditional_percentile_interval_pp"]:
            self.assertAlmostEqual(expected, endpoint, places=9)
        self.assertNotAlmostEqual(12, comparison["point_delta_pp"], places=2)

    def test_benchmark_and_four_arms_share_the_same_draw_schedule(self):
        common = [.02 if (index // 20) % 2 else -.01 for index in range(120)]
        changes = {name: common for name in (*uncertainty.ARMS, "INDUSTRY_BASKET")}
        changes["B_CALIBRATION_EV"] = [value + .0001 for value in common]
        result = uncertainty.analyze(report(changes), config())
        self.assertEqual(result["comparisons"]["B_CALIBRATION_EV"]["conditional_percentile_interval_pp"],
                         result["arm_excess"]["B_CALIBRATION_EV"]["conditional_percentile_interval_pp"])
        self.assertEqual([0, 0], result["arm_excess"]["A_BASELINE"]["conditional_percentile_interval_pp"])
        self.assertGreater(result["arm_excess"]["B_CALIBRATION_EV"]["conditional_percentile_interval_pp"][1],
                           result["arm_excess"]["B_CALIBRATION_EV"]["conditional_percentile_interval_pp"][0])

    def test_deterministic_seed_and_draw_digest_survive_mapping_order(self):
        source = report()
        first = uncertainty.analyze(source, config())
        source["arms"] = dict(reversed(list(source["arms"].items())))
        self.assertEqual(first, uncertainty.analyze(source, config()))
        altered = config()
        altered["seed"] += 1
        self.assertNotEqual(first["draw_schedule_sha256"], uncertainty.analyze(source, altered)["draw_schedule_sha256"])
        self.assertIn("research_portfolio_uncertainty.py", pipeline.implementation_identity())

    def test_circular_blocks_preserve_order_wrap_and_trim_without_dropping_days(self):
        class LastStart:
            def randrange(self, count):
                return count - 1
        selected = uncertainty.blocks(LastStart(), 123, 20)
        self.assertEqual([(122, 20)] * 6 + [(122, 3)], selected)
        expanded = [(start + offset) % 123 for start, take in selected for offset in range(take)]
        self.assertEqual([122, 0, 1, 2], expanded[:4])
        self.assertEqual(123, len(expanded))

    def test_short_paths_keep_point_estimates_but_hide_intervals(self):
        result = uncertainty.analyze(report(count=20), config())
        self.assertEqual("INSUFFICIENT_DATE_BLOCK_SUPPORT", result["status"])
        self.assertEqual(20, result["return_days"])
        self.assertEqual(1, result["block_equivalents_floor"])
        self.assertEqual(0, result["completed_resamples"])
        self.assertIsNone(result["draw_schedule_sha256"])
        self.assertEqual(0, result["comparisons"]["B_CALIBRATION_EV"]["point_delta_pp"])
        self.assertIsNone(result["comparisons"]["B_CALIBRATION_EV"]["conditional_percentile_interval_pp"])

    def test_incomplete_arm_or_benchmark_blocks_the_full_common_comparison(self):
        for target in ("B_CALIBRATION_EV", "INDUSTRY_BASKET"):
            source = report()
            row = source["industry_benchmark"] if target == "INDUSTRY_BASKET" else source["arms"][target]
            row["status"] = "INCOMPLETE"
            result = uncertainty.analyze(source, config())
            self.assertEqual("INCOMPLETE_COMMON_PATHS", result["status"])
            self.assertTrue(all(value["point_delta_pp"] is None for value in result["comparisons"].values()))
            self.assertEqual(0, result["completed_resamples"])

    def test_missing_duplicate_misaligned_or_invalid_nav_is_not_silently_removed(self):
        for change in (lambda rows: rows.pop(20), lambda rows: rows[20].update(date=rows[19]["date"]),
                       lambda rows: rows[20].update(nav_cny=None), lambda rows: rows[20].update(nav_cny=0),
                       lambda rows: rows[20].update(nav_cny=True), lambda rows: rows[0].update(nav_cny=9999)):
            source = report()
            change(source["arms"]["C_KRONOS"]["daily"])
            with self.assertRaises(ValueError):
                uncertainty.analyze(source, config())
        source = report()
        source["industry_benchmark"]["daily"].pop(22)
        with self.assertRaisesRegex(ValueError, "错配日期"):
            uncertainty.analyze(source, config())

    def test_configuration_is_explicit_bounded_and_not_silently_defaulted(self):
        self.assertEqual("NOT_CONFIGURED", uncertainty.analyze({}, None)["status"])
        for key, value in (("resamples", 2001), ("resamples", True), ("seed", -1),
                           ("block_length_sessions", 1), ("confidence_level", float("nan")),
                           ("confidence_level", .999), ("statistic", "DAILY_MEAN"),
                           ("min_return_days", 20), ("min_block_equivalents", 6), ("unexpected", 1)):
            invalid = config()
            invalid[key] = value
            with self.assertRaises(ValueError):
                uncertainty.validate_config(invalid)
        invalid = config()
        del invalid["seed"]
        with self.assertRaises(ValueError):
            uncertainty.validate_config(invalid)

    def test_explosive_resample_cancels_all_intervals_instead_of_selecting_favorable_draws(self):
        changes = [1 if (index // 20) % 2 == 0 else -.5 for index in range(120)]
        source = report({name: changes for name in (*uncertainty.ARMS, "INDUSTRY_BASKET")})
        result = uncertainty.analyze(source, config())
        self.assertEqual("NUMERICAL_RANGE_UNSUPPORTED", result["status"])
        self.assertLess(result["completed_resamples"], result["requested_resamples"])
        self.assertTrue(all(value["conditional_percentile_interval_pp"] is None for value in result["comparisons"].values()))
        self.assertTrue(all(value["conditional_percentile_interval_pp"] is None for value in result["arm_excess"].values()))
        self.assertIsNone(result["draw_schedule_sha256"])


class RegisteredPortfolioUncertaintyTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        windows_fixture.configure(self.fixture)
        self.fixture.documents["execution"]["portfolio_validation"]["paired_date_blocks"] = config()
        self.fixture.save_document("execution")

    def test_all_windows_expose_short_support_without_enabling_adoption(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        run = pipeline.run(bundle, "build-portfolio-validation", windows_fixture.payload(spec, evidence), output)
        result = pipeline.verify_record(run)["result"]
        for scope in result["scopes"].values():
            self.assertEqual("INSUFFICIENT_DATE_BLOCK_SUPPORT", scope["paired_date_blocks"]["status"])
        self.assertTrue(all(arm["decision"] == "NOT_ADOPTED" for arm in result["arms"].values()))
        self.assertTrue(all("ADOPTION_INTERVAL_ASSUMPTIONS_AND_MULTIPLICITY_NOT_VALIDATED" in arm["reasons"] for arm in result["arms"].values()))

    def test_same_holdout_cannot_change_block_seed_after_viewing_results(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", windows_fixture.payload(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_validation"]["paired_date_blocks"]["seed"] += 1
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        changed_spec, changed_evidence = pipeline.context(changed)
        inputs = windows_fixture.payload(changed_spec, changed_evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
