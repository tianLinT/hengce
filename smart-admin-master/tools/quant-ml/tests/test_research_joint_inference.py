"""Synthetic finite budgets and audit gaps, never valid p-values or financial performance."""

import copy
import json
import shutil
import subprocess
import sys
import unittest
from fractions import Fraction
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_joint_inference as joint
import research_pipeline as pipeline
import research_portfolio_validation as validation
import register_research_protocol as protocol
import test_research_portfolio_validation as windows_fixture
import test_research_protocol as protocol_fixture
import test_research_window_summary as summary_fixture


def policy():
    return {"schema_version": "hengce.quant.joint-inference-plan.v1", "method": "BONFERRONI_FIXED_CLAIMS_AND_ATTEMPTS",
            "claim_scope": "B_C_D_VS_A_ALL_SCOPES_FIVE_PORTFOLIO_LIMITS", "attempt_scope": "ALL_MAX_ATTEMPTS_NO_BUDGET_REUSE",
            "look_policy": "ONE_FINAL_SEALED_LOOK_PER_RESERVED_ATTEMPT",
            "auxiliary_policy": "NO_PROMOTION_FROM_CALIBRATION_FORECAST_ATTRIBUTION_OR_EVENT_DIAGNOSTICS",
            "marginal_policy": "NOT_IMPLEMENTED_NO_PVALUE_INTERVAL_OR_ADOPTION", "max_tests": 3000,
            "family_alpha_fraction": {"numerator": 1, "denominator": 20}}


class JointPlanTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        windows_fixture.configure(self.fixture)
        self.spec, self.evidence = self.fixture.spec, self.fixture.documents
        config = self.evidence["execution"]["portfolio_validation"]
        config[joint.window_summary.KEY] = summary_fixture.policy()
        config[joint.KEY] = policy()
        self.fixture.save_document("execution")

    def plan(self):
        return joint.compile_plan(self.spec, self.evidence)

    def configured(self):
        return self.evidence["execution"]["portfolio_validation"][joint.KEY]

    def actual_report(self):
        return validation.generate(self.spec, self.evidence, windows_fixture.payload(self.spec, self.evidence))

    def test_exact_budget_reserves_all_candidates_windows_metrics_and_attempts(self):
        plan = self.plan()
        self.assertEqual(150, plan["total_test_slots"])
        self.assertEqual(75, plan["claims_per_attempt"])
        self.assertEqual({"numerator": 1, "denominator": 3000}, plan["per_test_alpha_fraction"])
        self.assertEqual({"numerator": 2999, "denominator": 3000}, plan["planned_nominal_coverage_fraction"])
        total = sum((Fraction(row["alpha_fraction"]["numerator"], row["alpha_fraction"]["denominator"]) for row in plan["slots"]), Fraction(0))
        self.assertEqual(Fraction(1, 20), total)
        self.assertFalse(plan["family_error_control_established"])
        self.assertFalse(plan["unused_slots_can_be_reallocated"])
        self.assertFalse(plan["future_variant_parameters_known"])

    def test_inventory_is_complete_unique_and_uses_frozen_direction_and_thresholds(self):
        plan = self.plan()
        keys = {(row["attempt_number"], row["scope_name"], row["candidate"], row["metric"]) for row in plan["slots"]}
        self.assertEqual(150, len(keys))
        self.assertEqual(150, len({row["slot_id"] for row in plan["slots"]}))
        for row in plan["slots"]:
            _, threshold, direction = joint.window_summary.METRICS[row["metric"]]
            self.assertEqual(self.spec[threshold], row["threshold_pp"])
            self.assertEqual("LOWER_AT_LEAST" if direction == "AT_LEAST" else "UPPER_AT_MOST", row["required_bound"])
            self.assertEqual("A_BASELINE", row["baseline"])

    def test_fraction_must_be_reduced_bounded_positive_and_not_boolean(self):
        for value in ({"numerator": True, "denominator": 20}, {"numerator": 0, "denominator": 20},
                      {"numerator": 1, "denominator": 0}, {"numerator": 2, "denominator": 40},
                      {"numerator": 1, "denominator": 2}, {"numerator": 1, "denominator": 1000001}, .05):
            self.configured()["family_alpha_fraction"] = value
            with self.assertRaises(ValueError):
                self.plan()

    def test_budget_cannot_drop_slots_or_truncate_large_attempt_count(self):
        self.configured()["max_tests"] = 149
        with self.assertRaisesRegex(ValueError, "超过预算"):
            self.plan()
        self.configured()["max_tests"] = 3000
        self.spec["max_attempts"] = 10000
        with self.assertRaisesRegex(ValueError, "超过预算"):
            self.plan()

    def test_claim_scope_auxiliary_and_look_rules_cannot_be_relaxed(self):
        original = copy.deepcopy(self.configured())
        for field, value in (("claim_scope", "BEST_CANDIDATE_ONLY"), ("attempt_scope", "ONLY_COMPLETED_ATTEMPTS"),
                             ("look_policy", "REPEATED_LOOKS_ALLOWED"), ("auxiliary_policy", "SELECT_BEST_T5_T10_T20"),
                             ("marginal_policy", "VALIDATED"), ("max_tests", True), ("p_value", .001)):
            self.evidence["execution"]["portfolio_validation"][joint.KEY] = dict(original, **{field: value})
            with self.assertRaises(ValueError):
                self.plan()

    def test_missing_required_summary_or_window_is_rejected_at_registration(self):
        del self.evidence["execution"]["portfolio_validation"][joint.window_summary.KEY]
        self.fixture.save_document("execution")
        with self.assertRaises(ValueError):
            self.fixture.register()
        self.assertFalse((self.fixture.root / "bundles").exists())
        self.evidence["execution"]["portfolio_validation"][joint.window_summary.KEY] = summary_fixture.policy()
        self.evidence["execution"]["portfolio_validation"]["scopes"].pop()
        self.fixture.save_document("execution")
        with self.assertRaises(ValueError):
            self.fixture.register()
        self.assertFalse((self.fixture.root / "bundles").exists())

    def test_optional_plan_leaves_legacy_registration_without_new_file(self):
        del self.evidence["execution"]["portfolio_validation"][joint.KEY]
        self.fixture.save_document("execution")
        self.assertIsNone(self.plan())
        bundle = self.fixture.register()
        self.assertFalse((bundle / joint.SNAPSHOT).exists())
        report = self.actual_report()
        self.assertEqual("NOT_CONFIGURED", report["joint_inference_readiness"]["status"])

    def test_legacy_verifier_remains_standalone_with_only_standard_library(self):
        del self.evidence["execution"]["portfolio_validation"][joint.KEY]
        self.fixture.save_document("execution")
        bundle = self.fixture.register()
        script = self.fixture.root / "standalone_register.py"
        shutil.copyfile(Path(protocol.__file__), script)
        result = subprocess.run([sys.executable, "-I", str(script), "verify", "--bundle", str(bundle)],
                                cwd=self.fixture.root, capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)

    def test_registration_seals_plan_and_repeated_registration_preserves_bytes(self):
        bundle = self.fixture.register()
        path = bundle / joint.SNAPSHOT
        before = path.read_bytes()
        registered = json.loads(before)
        self.assertEqual(bundle.name, registered["protocol_sha256"])
        self.assertEqual(self.plan(), registered["compiled_plan"])
        self.assertEqual(bundle, self.fixture.register())
        self.assertEqual(before, path.read_bytes())
        protocol.verify(bundle)

    def test_modified_sealed_inventory_is_not_accepted_even_if_json_is_valid(self):
        bundle = self.fixture.register()
        path = bundle / joint.SNAPSHOT
        content = json.loads(path.read_text(encoding="utf-8"))
        content["compiled_plan"]["slots"].pop()
        path.write_text(json.dumps(content), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "事前联合计划封存"):
            protocol.verify(bundle)

    def test_missing_plan_snapshot_cannot_be_rebuilt_after_the_fact(self):
        bundle = self.fixture.register()
        (bundle / joint.SNAPSHOT).unlink()
        with self.assertRaisesRegex(ValueError, "事前联合计划封存缺失"):
            self.fixture.register()
        self.assertFalse((bundle / joint.SNAPSHOT).exists())

    def test_legacy_bundle_cannot_gain_preregistration_by_attaching_a_file(self):
        del self.evidence["execution"]["portfolio_validation"][joint.KEY]
        self.fixture.save_document("execution")
        bundle = self.fixture.register()
        (bundle / joint.SNAPSHOT).write_text("{}", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "旧协议未声明"):
            protocol.verify(bundle)

    def test_plan_id_is_stable_when_only_future_attempt_variant_parameters_change(self):
        first = self.plan()
        self.evidence["variants"]["arms"]["C_KRONOS"]["parameters"]["kronos"]["model"] = "SYNTHETIC_NEXT_MODEL"
        self.evidence["variants"]["arms"]["D_COMBINED"]["parameters"]["kronos"]["model"] = "SYNTHETIC_NEXT_MODEL"
        self.spec["name"] = "SYNTHETIC_NEXT_ATTEMPT"
        self.assertEqual(first, self.plan())
        self.assertFalse(first["future_variant_parameters_known"])

    def test_actual_report_binds_current_slots_without_releasing_future_budget(self):
        report = self.actual_report()
        readiness = report["joint_inference_readiness"]
        self.assertEqual("PLAN_BOUND_INFERENCE_NOT_READY", readiness["status"])
        self.assertEqual(150, readiness["total_reserved_test_slots"])
        self.assertEqual(75, readiness["current_attempt_test_slots"])
        self.assertFalse(readiness["unused_future_attempt_budget_released"])
        self.assertTrue(all(row["p_value"] is None and row["adoption_bound_pp"] is None for row in readiness["claims"]))
        self.assertTrue(all(row["decision"] == "NOT_ADOPTED" for row in report["arms"].values()))
        self.assertIn("JOINT_INFERENCE:VALID_MARGINAL_RETURN_INFERENCE_NOT_IMPLEMENTED", report["arms"]["B_CALIBRATION_EV"]["reasons"])

    def test_attempt_identity_must_be_a_reserved_positive_integer(self):
        report = self.actual_report()
        for attempt in (None, True, 0, 3):
            with self.assertRaisesRegex(ValueError, "实际尝试序号"):
                joint.audit(self.spec, self.evidence, report["scopes"], report["paired_window_summary"], attempt)

    def test_nominal_conditional_level_is_not_marginal_validity(self):
        report = self.actual_report()
        for scoped in report["scopes"].values():
            scoped["paired_date_blocks"] = {"status": "CONDITIONAL_PATH_DIAGNOSTIC_ONLY", "config": {"confidence_level": .95}}
        readiness = joint.audit(self.spec, self.evidence, report["scopes"], report["paired_window_summary"], 1)
        self.assertTrue(all(row["nominal_level_meets_planned_slot"] is False for row in readiness["windows"].values()))
        for scoped in report["scopes"].values():
            scoped["paired_date_blocks"]["config"]["confidence_level"] = .999999
        readiness = joint.audit(self.spec, self.evidence, report["scopes"], report["paired_window_summary"], 1)
        self.assertTrue(all(row["nominal_level_meets_planned_slot"] is True for row in readiness["windows"].values()))
        self.assertTrue(all(row["marginal_validity_established"] is False for row in readiness["windows"].values()))
        self.assertFalse(readiness["family_error_control_established"])
        self.assertFalse(readiness["adoption_interval_validated"])

    def test_forged_compiled_plan_cannot_remove_failed_slots(self):
        report = self.actual_report()
        plan = self.plan()
        plan["slots"].pop()
        with self.assertRaisesRegex(ValueError, "清单与冻结协议不一致"):
            joint.audit(self.spec, self.evidence, report["scopes"], report["paired_window_summary"], 1, plan)

    def test_missing_report_window_cannot_shrink_plan_budget(self):
        report = self.actual_report()
        del report["scopes"]["fixed_time_holdout"]
        with self.assertRaisesRegex(ValueError, "不能漏交失败窗口"):
            joint.audit(self.spec, self.evidence, report["scopes"], report["paired_window_summary"], 1)

    def test_output_mutation_cannot_change_future_plan_or_global_gap_reasons(self):
        first = self.plan()
        first["limitations"].clear()
        self.assertIn("VALID_MARGINAL_RETURN_INFERENCE_NOT_IMPLEMENTED", self.plan()["limitations"])
        report = self.actual_report()
        before = copy.deepcopy(report)
        joint.audit(self.spec, self.evidence, report["scopes"], report["paired_window_summary"], 1)
        self.assertEqual(before, report)


class RegisteredJointRunTest(unittest.TestCase):
    def setUp(self):
        self.base = JointPlanTest()
        self.base.setUp()
        self.addCleanup(self.base.doCleanups)
        self.fixture, self.spec, self.evidence = self.base.fixture, self.base.spec, self.base.evidence
        self.output = self.fixture.root / "runs"

    def test_registered_runs_are_idempotent_and_implementation_bound(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs = windows_fixture.payload(spec, evidence)
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, self.output)
        self.assertEqual(path, pipeline.run(bundle, "build-portfolio-validation", inputs, self.output))
        result = pipeline.verify_record(path)["result"]
        sealed = json.loads((bundle / joint.SNAPSHOT).read_text(encoding="utf-8"))
        self.assertEqual(sealed["compiled_plan"]["compiled_plan_sha256"], result["joint_inference_readiness"]["compiled_plan_sha256"])
        self.assertIn("research_joint_inference.py", pipeline.implementation_identity())

    def test_remove_or_weaken_plan_after_viewing_cannot_reset_family(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        pipeline.run(bundle, "build-portfolio-validation", windows_fixture.payload(spec, evidence), self.output)
        original = copy.deepcopy(self.evidence["execution"])
        for mode in ("REMOVE", "CHANGE_ALPHA", "MORE_ATTEMPTS"):
            self.evidence["execution"] = copy.deepcopy(original)
            self.spec["max_attempts"] = 2
            config = self.evidence["execution"]["portfolio_validation"]
            if mode == "REMOVE":
                del config[joint.KEY]
            elif mode == "CHANGE_ALPHA":
                config[joint.KEY]["family_alpha_fraction"] = {"numerator": 1, "denominator": 25}
            else:
                self.spec["max_attempts"] = 3
            self.fixture.save_document("execution")
            changed = self.fixture.register()
            spec, evidence = pipeline.context(changed)
            inputs = windows_fixture.payload(spec, evidence)
            inputs["attempt_number"] = 2
            with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
                pipeline.run(changed, "build-portfolio-validation", inputs, self.output)

    def test_old_viewed_family_cannot_retroactively_add_joint_plan(self):
        del self.evidence["execution"]["portfolio_validation"][joint.KEY]
        self.fixture.save_document("execution")
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        pipeline.run(bundle, "build-portfolio-validation", windows_fixture.payload(spec, evidence), self.output)
        self.evidence["execution"]["portfolio_validation"][joint.KEY] = policy()
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = windows_fixture.payload(spec, evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, self.output)

    def test_failed_attempt_remains_reserved_and_does_not_release_alpha(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        failed = windows_fixture.payload(spec, evidence)
        del failed["scope_inputs"]["fixed_time_holdout"]
        with self.assertRaises(ValueError):
            pipeline.run(bundle, "build-portfolio-validation", failed, self.output)
        self.assertEqual(1, len(list((self.output / "experiment-families").glob("*/1.json"))))
        inputs = windows_fixture.payload(spec, evidence)
        with self.assertRaisesRegex(ValueError, "替换失败报告"):
            pipeline.run(bundle, "build-portfolio-validation", inputs, self.output)
        inputs["attempt_number"] = 2
        path = pipeline.run(bundle, "build-portfolio-validation", inputs, self.output)
        readiness = pipeline.verify_record(path)["result"]["joint_inference_readiness"]
        self.assertEqual(150, readiness["total_reserved_test_slots"])
        self.assertEqual({"numerator": 1, "denominator": 3000}, readiness["per_test_alpha_fraction"])
        self.assertFalse(readiness["unused_future_attempt_budget_released"])

    def test_new_variant_uses_remaining_attempt_slot_without_reset_or_inference_claim(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        first = pipeline.run(bundle, "build-portfolio-validation", windows_fixture.payload(spec, evidence), self.output)
        for arm in ("C_KRONOS", "D_COMBINED"):
            self.evidence["variants"]["arms"][arm]["parameters"]["kronos"]["model"] = "SYNTHETIC_SECOND_VARIANT"
        self.fixture.save_document("variants")
        changed = self.fixture.register()
        spec, evidence = pipeline.context(changed)
        inputs = windows_fixture.payload(spec, evidence)
        with self.assertRaisesRegex(ValueError, "替换失败报告"):
            pipeline.run(changed, "build-portfolio-validation", inputs, self.output)
        inputs["attempt_number"] = 2
        second = pipeline.run(changed, "build-portfolio-validation", inputs, self.output)
        left = pipeline.verify_record(first)["result"]["joint_inference_readiness"]
        right = pipeline.verify_record(second)["result"]["joint_inference_readiness"]
        self.assertEqual(left["compiled_plan_sha256"], right["compiled_plan_sha256"])
        self.assertEqual(left["family_sha256"], right["family_sha256"])
        self.assertEqual(2, right["attempt_number"])
        self.assertFalse(right["family_error_control_established"])


if __name__ == "__main__":
    unittest.main()
