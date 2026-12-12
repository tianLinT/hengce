import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_adoption as adoption


def fixture():
    spec = {"min_rolling_windows": 3, "max_attempts": 2, "min_events_per_arm": 20, "min_securities_per_arm": 10,
            "min_excess_improvement_pp": 0.5, "min_brier_improvement": 0.01,
            "max_drawdown_worsening_pp": 0, "max_tail_loss_worsening_pp": 0,
            "max_turnover_increase_pp": 0, "max_coverage_drop_pp": 0}
    scope = {"events": 100, "securities": 20, "months": 6, "excess_delta_pp": 1, "excess_delta_lower_pp": 0.6,
             "drawdown_worsening_pp": 0, "tail_loss_worsening_pp": 0, "turnover_increase_pp": 0,
             "coverage_drop_pp": 0, "brier_improvement": 0.02}
    names = ("rolling_1", "rolling_2", "rolling_3", "fixed_time_holdout", "independent_security_holdout")
    report = {"protocol_sha256": adoption.checksum(adoption.canonical(spec).encode()), "attempt_number": 1,
              "comparison_basis": "PAIRED_SAME_UNIVERSE_EXECUTION_AND_COST",
              "correlation_audit": "SECURITY_AND_MONTH_BLOCKS_AUDITED",
              "arms": {arm: {"status": "COMPLETED", "probability_output": True,
                             "scopes": {name: copy.deepcopy(scope) for name in names}} for arm in adoption.ARMS}}
    return spec, report


class ResearchAdoptionTest(unittest.TestCase):
    def test_supported_history_only_allows_forward_review_not_formal_use(self):
        spec, report = fixture()
        result = adoption.classify(spec, report)
        for arm in result["arms"].values():
            self.assertEqual("SUPPORTED_FOR_FORWARD_REVIEW", arm["decision"])
            self.assertFalse(arm["formal_allowed"])
            self.assertFalse(arm["buy_allowed"])

    def test_positive_mean_but_uncertain_or_riskier_results_are_not_adopted(self):
        for key, value in (("excess_delta_lower_pp", -0.1), ("drawdown_worsening_pp", 0.1),
                           ("coverage_drop_pp", 0.01), ("events", 1), ("brier_improvement", 0)):
            spec, report = fixture()
            report["arms"]["B_CALIBRATION_EV"]["scopes"]["fixed_time_holdout"][key] = value
            result = adoption.classify(spec, report)
            self.assertEqual("NOT_ADOPTED", result["arms"]["B_CALIBRATION_EV"]["decision"])
            self.assertEqual("NOT_ADOPTED", result["arms"]["D_COMBINED"]["decision"])

    def test_missing_arm_does_not_allow_combination_to_hide_failed_component(self):
        spec, report = fixture()
        report["arms"].pop("C_KRONOS")
        result = adoption.classify(spec, report)
        self.assertEqual("NOT_ADOPTED", result["arms"]["D_COMBINED"]["decision"])

    def test_wrong_protocol_or_excess_attempts_are_rejected(self):
        for key, value in (("protocol_sha256", "bad"), ("attempt_number", 3), ("correlation_audit", "UNKNOWN")):
            spec, report = fixture()
            report[key] = value
            self.assertTrue(all(arm["decision"] == "NOT_ADOPTED" for arm in adoption.classify(spec, report)["arms"].values()))


if __name__ == "__main__":
    unittest.main()
