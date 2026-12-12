"""E4 conservative classification of already-computed research comparisons. Never publishes a strategy."""

import math

from register_research_protocol import canonical, checksum, require

ARMS = ("B_CALIBRATION_EV", "C_KRONOS", "D_COMBINED")
LIMITS = {"drawdown_worsening_pp": "max_drawdown_worsening_pp",
          "tail_loss_worsening_pp": "max_tail_loss_worsening_pp",
          "turnover_increase_pp": "max_turnover_increase_pp", "coverage_drop_pp": "max_coverage_drop_pp"}


def finite(value):
    return type(value) in (float, int) and math.isfinite(value)


def classify(spec, report):
    """Pure classifier for tests/research; report authenticity and statistics require separate audit."""
    identity = checksum(canonical(spec).encode("utf-8"))
    required_scopes = ["rolling_" + str(index + 1) for index in range(spec["min_rolling_windows"])]
    required_scopes += ["fixed_time_holdout", "independent_security_holdout"]
    global_reasons = []
    if report.get("protocol_sha256") != identity:
        global_reasons.append("PROTOCOL_MISMATCH")
    if type(report.get("attempt_number")) is not int or not 1 <= report["attempt_number"] <= spec["max_attempts"]:
        global_reasons.append("ATTEMPT_LIMIT_OR_ID_INVALID")
    if report.get("comparison_basis") != "PAIRED_SAME_UNIVERSE_EXECUTION_AND_COST":
        global_reasons.append("COMPARISON_BASIS_UNVERIFIED")
    if report.get("correlation_audit") != "SECURITY_AND_MONTH_BLOCKS_AUDITED":
        global_reasons.append("CORRELATION_NOT_AUDITED")
    results = {}
    for arm in ARMS:
        reasons = list(global_reasons)
        candidate = report.get("arms", {}).get(arm)
        if not isinstance(candidate, dict):
            reasons.append("ARM_MISSING")
            candidate = {}
        if candidate.get("status") != "COMPLETED":
            reasons.append("ARM_NOT_COMPLETED")
        if type(candidate.get("probability_output")) is not bool:
            reasons.append("PROBABILITY_SCOPE_UNDECLARED")
        scopes = candidate.get("scopes", {})
        for name in required_scopes:
            scope = scopes.get(name)
            if not isinstance(scope, dict):
                reasons.append(name + ":MISSING")
                continue
            for key, minimum in (("events", spec["min_events_per_arm"]),
                                 ("securities", spec["min_securities_per_arm"]), ("months", 5)):
                if type(scope.get(key)) is not int or scope[key] < minimum:
                    reasons.append(name + ":INSUFFICIENT_" + key.upper())
            estimate, lower = scope.get("excess_delta_pp"), scope.get("excess_delta_lower_pp")
            if not finite(estimate) or not finite(lower) or lower > estimate:
                reasons.append(name + ":INVALID_EXCESS_ESTIMATE")
            elif lower < spec["min_excess_improvement_pp"]:
                reasons.append(name + ":IMPROVEMENT_NOT_SUPPORTED")
            for metric, threshold in LIMITS.items():
                value = scope.get(metric)
                if not finite(value) or value > spec[threshold]:
                    reasons.append(name + ":RISK_OR_COVERAGE_" + metric.upper())
            if candidate.get("probability_output") is True:
                value = scope.get("brier_improvement")
                if not finite(value) or value < spec["min_brier_improvement"]:
                    reasons.append(name + ":CALIBRATION_NOT_IMPROVED")
        results[arm] = {"decision": "NOT_ADOPTED" if reasons else "SUPPORTED_FOR_FORWARD_REVIEW",
                        "reasons": sorted(set(reasons)), "formal_allowed": False, "buy_allowed": False}
    # Combination support never promotes a failed single component.
    if any(results[arm]["decision"] == "NOT_ADOPTED" for arm in ARMS[:2]):
        results["D_COMBINED"]["decision"] = "NOT_ADOPTED"
        results["D_COMBINED"]["reasons"].append("COMPONENT_NOT_INDEPENDENTLY_SUPPORTED")
    return {"research_only": True, "formal_allowed": False, "protocol_sha256": identity, "arms": results,
            "note": "仅分类已计算的研究报告；来源真实性、配对统计、协议家族尝试上限及真实前向仍须独立审核，不发布策略。"}


def evaluate_registered_bundle(bundle, report, output=None):
    """Registered entry point must use the persistent pipeline, including family trial limits."""
    require(output is not None, "登记报告必须指定统一审计目录，不能绕过尝试记录")
    from research_pipeline import run, verify_record
    target = run(bundle, "classify-comparison", report, output)
    return verify_record(target)["result"]
