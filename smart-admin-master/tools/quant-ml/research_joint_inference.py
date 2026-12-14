"""Freeze a finite claim/attempt error budget. Arithmetic planning is not valid inference."""

import math
from fractions import Fraction

from register_research_protocol import require
from research_attempt_family import family_identity
from research_comparison import ARMS
from research_labels import digest
import research_window_summary as window_summary


KEY = "joint_inference_plan"
SNAPSHOT = "joint-inference-plan.json"
GAPS = ["VALID_MARGINAL_RETURN_INFERENCE_NOT_IMPLEMENTED", "SECURITY_MONTH_DEPENDENCE_NOT_VALIDATED",
        "STATIONARITY_AND_SHARED_BASELINE_CORRELATION_NOT_VALIDATED", "ADAPTIVE_REUSE_AND_OPTIONAL_STOPPING_NOT_VALIDATED",
        "ORIGINAL_SOURCES_AND_EXECUTION_CAPACITY_NOT_AUTHENTICATED", "TRUSTED_PREREGISTRATION_AND_UNSEEN_HOLDOUT_NOT_ESTABLISHED",
        "MODEL_PRETRAINING_AND_FEATURE_VISIBILITY_NOT_AUDITED",
        "LOCAL_FAMILY_ROOT_AND_PARTIAL_HOLDOUT_OVERLAP_NOT_GLOBALLY_AUDITED",
        "AUXILIARY_DIAGNOSTICS_NOT_ELIGIBLE_FOR_SELECTION"]


def fraction(value):
    require(isinstance(value, dict) and set(value) == {"numerator", "denominator"}
            and all(type(value[key]) is int and 1 <= value[key] <= 1000000 for key in value), "错误预算须为有界正整数分数")
    result = Fraction(value["numerator"], value["denominator"])
    require(math.gcd(value["numerator"], value["denominator"]) == 1 and 0 < result <= Fraction(1, 10), "家族错误预算须为不高于1/10的最简正分数")
    return result


def encoded(value):
    return {"numerator": value.numerator, "denominator": value.denominator}


def validate_policy(policy):
    expected = {"schema_version": "hengce.quant.joint-inference-plan.v1", "method": "BONFERRONI_FIXED_CLAIMS_AND_ATTEMPTS",
                "claim_scope": "B_C_D_VS_A_ALL_SCOPES_FIVE_PORTFOLIO_LIMITS", "attempt_scope": "ALL_MAX_ATTEMPTS_NO_BUDGET_REUSE",
                "look_policy": "ONE_FINAL_SEALED_LOOK_PER_RESERVED_ATTEMPT",
                "auxiliary_policy": "NO_PROMOTION_FROM_CALIBRATION_FORECAST_ATTRIBUTION_OR_EVENT_DIAGNOSTICS",
                "marginal_policy": "NOT_IMPLEMENTED_NO_PVALUE_INTERVAL_OR_ADOPTION"}
    require(isinstance(policy, dict) and set(policy) == set(expected) | {"family_alpha_fraction", "max_tests"}
            and all(policy[key] == value for key, value in expected.items()), "联合计划须冻结完整方案/窗口/五指标/全部尝试，不能声称已实现有效推断")
    require(type(policy["max_tests"]) is int and 1 <= policy["max_tests"] <= 3000, "联合计划检验槽位预算须为1～3000整数")
    return fraction(policy["family_alpha_fraction"])


def compile_plan(spec, evidence):
    config = evidence["execution"].get("portfolio_validation", {})
    policy = config.get(KEY) if isinstance(config, dict) else None
    if policy is None:
        return None
    alpha = validate_policy(policy)
    window_summary.validate_policy(config.get(window_summary.KEY))
    from research_portfolio_validation import scopes
    windows = scopes(spec, evidence)
    benchmark = evidence["execution"].get("portfolio_benchmark")
    require(isinstance(benchmark, dict) and benchmark.get("definition") == spec["benchmark_definition"]
            == "NET_PORTFOLIO_MINUS_GROSS_FROZEN_INDUSTRY_BASKET", "联合计划仅支持原共同毛行业篮子配对组合指标")
    attempts = spec["max_attempts"]
    require(type(attempts) is int and attempts >= 1, "联合计划须预先保留全部尝试次数")
    total = attempts * len(windows) * len(ARMS[1:]) * len(window_summary.METRICS)
    require(total <= policy["max_tests"], "联合检验槽位超过预算，不能删方案/窗口/指标或少算失败尝试")
    thresholds = {key: spec[key] for _, key, _ in window_summary.METRICS.values()}
    require(all(window_summary.finite(value) and value >= 0 for value in thresholds.values())
            and thresholds["min_excess_improvement_pp"] > 0, "联合计划阈值须取原协议的有效改善及风险界限")
    design = {"family_sha256": family_identity(evidence), "policy": policy, "scopes": windows,
              "thresholds": thresholds, "max_attempts": attempts}
    plan_id, per_test, slots = digest(design), alpha / total, []
    for attempt in range(1, attempts + 1):
        for window in windows:
            for candidate in ARMS[1:]:
                for metric, (_, threshold, rule) in window_summary.METRICS.items():
                    slot = {"attempt_number": attempt, "scope_name": window["name"], "scope_sha256": digest(window),
                            "baseline": ARMS[0], "candidate": candidate, "metric": metric,
                            "required_bound": "LOWER_AT_LEAST" if rule == "AT_LEAST" else "UPPER_AT_MOST", "threshold_pp": spec[threshold]}
                    slots.append(dict(slot, slot_id=digest({"plan_sha256": plan_id, "slot": slot}), alpha_fraction=encoded(per_test)))
    require(sum((Fraction(row["alpha_fraction"]["numerator"], row["alpha_fraction"]["denominator"]) for row in slots), Fraction(0)) == alpha,
            "联合预算分配不守恒")
    return {"schema_version": "hengce.quant.compiled-joint-plan.v1", "status": "FROZEN_PLAN_STRUCTURE_ONLY",
            "compiled_plan_sha256": plan_id, "family_sha256": design["family_sha256"], "policy_sha256": digest(policy),
            "family_alpha_fraction": encoded(alpha), "per_test_alpha_fraction": encoded(per_test),
            "planned_nominal_coverage_fraction": encoded(1 - per_test), "total_test_slots": total,
            "claims_per_attempt": total // attempts, "max_attempts": attempts, "slots": slots,
            "unused_slots_can_be_reallocated": False, "future_variant_parameters_known": False,
            "arithmetic_budget_checked": True, "family_error_control_established": False,
            "marginal_inference_implemented": False, "adoption_interval_validated": False,
            "research_only": True, "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False,
            "limitations": list(GAPS)}


def envelope(protocol_id, plan):
    return {"schema_version": "hengce.quant.registered-joint-plan.v1", "protocol_sha256": protocol_id, "compiled_plan": plan}


def audit(spec, evidence, scoped_results, summary, attempt, plan=None):
    expected = compile_plan(spec, evidence)
    if plan is not None:
        require(plan == expected, "联合计划清单与冻结协议不一致，不能删槽位或替换预算")
    plan = expected
    result = {"schema_version": "hengce.quant.joint-inference-readiness.v1", "status": "NOT_CONFIGURED", "decision": "NOT_ADOPTED",
              "research_only": True, "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False,
              "family_error_control_established": False, "adoption_interval_validated": False, "marginal_inference_implemented": False}
    if plan is None:
        return result
    require(type(attempt) is int and 1 <= attempt <= plan["max_attempts"], "联合计划必须绑定已预留范围内的实际尝试序号")
    require(summary.get("status") == "ALL_WINDOWS_DIAGNOSTIC_ONLY", "联合计划须保留完整窗口点约束/支持汇总")
    expected = {row["scope_name"] for row in plan["slots"]}
    require(set(scoped_results) == set(summary["required_scopes"]) == expected, "联合计划不能漏交失败窗口或更换检验范围")
    selected = [row for row in plan["slots"] if row["attempt_number"] == attempt]
    rows = []
    for slot in selected:
        window = scoped_results[slot["scope_name"]]
        checked = summary["arms"][slot["candidate"]]["windows"][slot["scope_name"]]
        rows.append({"slot_id": slot["slot_id"], "scope_name": slot["scope_name"], "candidate": slot["candidate"], "metric": slot["metric"],
                     "point_check_status": checked["checks"][slot["metric"]]["status"], "all_support_constraints_met": checked["all_support_constraints_met"],
                     "scope_report_sha256": digest(window["report"]), "marginal_inference_status": "NOT_IMPLEMENTED",
                     "p_value": None, "adoption_bound_pp": None})
    windows = {}
    planned_alpha = Fraction(plan["per_test_alpha_fraction"]["numerator"], plan["per_test_alpha_fraction"]["denominator"])
    for name, scoped in scoped_results.items():
        report, diagnostic = scoped["report"], scoped["paired_date_blocks"]
        nominal = (diagnostic.get("config") or {}).get("confidence_level")
        comparable = window_summary.finite(nominal) and 0 < nominal < 1
        windows[name] = {"conditional_diagnostic_status": diagnostic["status"], "declared_nominal_level": nominal,
            "nominal_level_meets_planned_slot": 1 - Fraction(str(nominal)) <= planned_alpha if comparable else None,
            "normalized_source_binding_status": report["source_audit"]["status"],
            "pretrade_statuses": {arm: report["arms"][arm]["pretrade_review"]["status"] for arm in ARMS},
            "marginal_validity_established": False, "scope_report_sha256": digest(report)}
    result.update(status="PLAN_BOUND_INFERENCE_NOT_READY", compiled_plan_sha256=plan["compiled_plan_sha256"],
        family_sha256=plan["family_sha256"], attempt_number=attempt, total_reserved_test_slots=plan["total_test_slots"],
        current_attempt_test_slots=len(rows), family_alpha_fraction=dict(plan["family_alpha_fraction"]), per_test_alpha_fraction=dict(plan["per_test_alpha_fraction"]),
        planned_nominal_coverage_fraction=dict(plan["planned_nominal_coverage_fraction"]), claims=rows, windows=windows,
        current_summary_sha256=digest(summary), arithmetic_budget_checked=True,
        unused_future_attempt_budget_released=False, reasons=list(GAPS),
        note="仅核对事前槽位与预算；当前无有效单项推断/联合区间，不能从条件区间或点结果生成p值、准入下界或正式结论。")
    return result
