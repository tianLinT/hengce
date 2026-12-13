"""All-window point constraints and overlap diagnostics. No pooled return or adoption interval."""

import math
from itertools import combinations

from register_research_protocol import day, require
from research_comparison import ARMS
from research_labels import digest


KEY = "paired_window_summary"
METRICS = {"excess_delta_pp": ("fixed_industry_basket_excess_delta_pp", "min_excess_improvement_pp", "AT_LEAST"),
           "drawdown_worsening_pp": ("drawdown_worsening_pp", "max_drawdown_worsening_pp", "AT_MOST"),
           "tail_loss_worsening_pp": ("tail_loss_worsening_pp", "max_tail_loss_worsening_pp", "AT_MOST"),
           "turnover_increase_pp": ("gross_turnover_delta_pp", "max_turnover_increase_pp", "AT_MOST"),
           "coverage_drop_pp": ("filled_coverage_delta_pp", "max_coverage_drop_pp", "AT_MOST")}


def validate_policy(policy):
    require(policy == {"schema_version": "hengce.quant.paired-window-summary-policy.v1", "scope_policy": "ALL_REGISTERED_WINDOWS_NO_SELECTION",
                       "metric_basis": "FROZEN_SPEC_LIMITS_AND_COMMON_INDUSTRY_BASKET", "aggregation": "NO_POOLING_OR_AVERAGING",
                       "support_policy": "REPORT_FROZEN_AND_BOTH_FILLED_AND_UNIQUE", "decision_policy": "ALWAYS_NOT_ADOPTED_DIAGNOSTIC_ONLY"},
            "跨窗口汇总须冻结全部窗口、原阈值、不合并收益及仅诊断政策")


def finite(value):
    return type(value) in (int, float) and math.isfinite(value)


def check(value, limit, rule):
    known = finite(value)
    return {"value": value if known else None, "limit": limit, "rule": rule,
            "status": "MISSING" if not known else "MET" if (value >= limit if rule == "AT_LEAST" else value <= limit) else "FAILED"}


def all_checks(rows):
    states = {row["status"] for row in rows}
    return False if "FAILED" in states else None if "MISSING" in states else True


def point_status(checks):
    states = {row["status"] for row in checks.values()}
    return ("FAILURES_AND_GAPS" if "FAILED" in states and "MISSING" in states else "INPUT_GAPS" if "MISSING" in states
            else "POINT_CONSTRAINTS_FAILED" if "FAILED" in states else "ALL_POINT_CONSTRAINTS_MET_ONLY")


def counts(keys):
    return {"events": len(keys), "securities": len({key[0] for key in keys}), "months": len({key[1][:7] for key in keys})}


def opportunities(source):
    rows = source["opportunities"]
    require(isinstance(rows, list) and len(rows) <= 100000, "窗口机会清单数量/格式不支持，不截断事件")
    result = {}
    for row in rows:
        require(isinstance(row, dict) and type(row.get("security_id")) is int and row["security_id"] > 0, "窗口机会证券身份无效")
        day(row.get("observation_date"))
        key = (row["security_id"], row["observation_date"])
        require(key not in result and row.get("status") in ("FILLED", "UNFILLED", "NOT_SELECTED", "UNKNOWN"), "窗口机会重复或结果状态未知")
        result[key] = row["status"]
    return result


def support(spec, scoped, source, arm):
    base, candidate = opportunities(source["arms"][ARMS[0]]), opportunities(source["arms"][arm])
    require(set(base) == set(candidate) and counts(base) == scoped["support"], "配对机会必须是完整共同冻结集合，不能只交共同成交者")
    scope = scoped["scope"]
    require(all(key[0] in scope["security_ids"] and scope["start_date"] <= key[1] <= scope["end_date"] for key in base),
            "配对机会证券/日期越过冻结窗口")
    base_filled = {key for key, value in base.items() if value == "FILLED"}
    candidate_filled = {key for key, value in candidate.items() if value == "FILLED"}
    require(counts(base_filled) == scoped["filled_support"][ARMS[0]] and counts(candidate_filled) == scoped["filled_support"][arm], "成交支持与来源机会记录不一致")
    checks = {}
    for name, keys in (("frozen", set(base)), ("baseline_filled", base_filled), ("candidate_filled", candidate_filled)):
        observed = counts(keys)
        for metric, limit in (("events", spec["min_events_per_arm"]), ("securities", spec["min_securities_per_arm"]), ("months", 5)):
            checks[name + "_" + metric] = check(observed[metric], limit, "AT_LEAST")
    unresolved = {key for key in base if base[key] == "UNKNOWN" or candidate[key] == "UNKNOWN"}
    checks["unresolved_pair_events"] = check(len(unresolved), 0, "AT_MOST")
    return {"checks": checks, "common_filled": counts(base_filled & candidate_filled),
            "baseline_only_filled": counts(base_filled - candidate_filled), "candidate_only_filled": counts(candidate_filled - base_filled),
            "neither_filled": counts(set(base) - base_filled - candidate_filled), "unresolved_pair": counts(unresolved),
            "common_fill_only_comparison_used": False}, set(base), base_filled, candidate_filled


def conditional_interval(scoped, arm):
    diagnostic = scoped.get("paired_date_blocks", {})
    interval = diagnostic.get("comparisons", {}).get(arm, {}).get("conditional_percentile_interval_pp")
    valid = (diagnostic.get("status") == "CONDITIONAL_PATH_DIAGNOSTIC_ONLY" and isinstance(interval, list)
             and len(interval) == 2 and all(finite(value) for value in interval) and interval[0] <= interval[1])
    if valid:
        status = "CONDITIONAL_ONLY_NOT_ADOPTION"
    elif interval is not None or diagnostic.get("status") == "CONDITIONAL_PATH_DIAGNOSTIC_ONLY":
        status = "INVALID_CONDITIONAL_INTERVAL"
    else:
        status = diagnostic.get("status", "NOT_CONFIGURED")
    return {"status": status,
            "conditional_percentile_interval_pp": interval if valid else None, "adoption_interval_validated": False,
            "used_as_excess_delta_lower_pp": False}


def window(spec, name, scoped, source, arm):
    report = scoped["report"]
    comparison = report["comparisons"][arm]
    account_ready = all(report["arms"][key]["status"] == "COMPLETE_DESCRIPTIVE_ONLY" for key in (ARMS[0], arm))
    industry_ready = report["industry_benchmark"]["status"] == "COMPLETE_DESCRIPTIVE_ONLY"
    checks = {}
    for metric, (field, threshold, rule) in METRICS.items():
        value = comparison.get(field) if account_ready else None
        if ((metric == "excess_delta_pp" and not industry_ready)
                or (metric == "tail_loss_worsening_pp" and comparison.get("tail_status") != "DESCRIPTIVE_ONLY")):
            value = None
        if metric == "coverage_drop_pp" and finite(value):
            value = -value
        checks[metric] = check(value, spec[threshold], rule)
    paired_net, excess = comparison.get("net_return_delta_pp"), checks["excess_delta_pp"]["value"]
    consistent = (abs(paired_net - excess) <= 1e-8 if finite(paired_net) and finite(excess) else None)
    inconsistent = finite(excess) and consistent is not True
    if inconsistent:
        checks["excess_delta_pp"] = check(None, spec["min_excess_improvement_pp"], "AT_LEAST")
    summary = {"scope_name": name, "status": point_status(checks), "checks": checks,
               "all_point_constraints_met": all_checks(checks.values()), "conditional_interval": conditional_interval(scoped, arm),
               "scope_report_sha256": digest(report), "scope_source_sha256": digest(source),
               "return_days": len(report["sessions"]) - 1, "paired_excess_delta_consistent": consistent, "coverage_delta_consistent": None}
    improvement = checks["excess_delta_pp"]["value"]
    summary["point_improvement_label"] = ("UNKNOWN" if improvement is None else "POINT_WORSE" if improvement < 0
        else "POINT_BELOW_TARGET" if improvement < spec["min_excess_improvement_pp"] else "POINT_TARGET_MET_ONLY")
    try:
        paired, cohort, base_filled, candidate_filled = support(spec, scoped, source, arm)
    except (ValueError, TypeError, KeyError, OverflowError) as error:
        summary.update(support_status="SUPPORT_INPUT_GAPS", all_support_constraints_met=None,
                       support_issue=str(error)[:500])
        return summary, None
    summary.update(support_status="SUPPORT_THRESHOLDS_MET_ONLY" if all_checks(paired["checks"].values()) else "SUPPORT_INSUFFICIENT",
                   all_support_constraints_met=all_checks(paired["checks"].values()), paired_support=paired)
    coverage = comparison.get("filled_coverage_delta_pp")
    actual_coverage = (len(candidate_filled) - len(base_filled)) / len(cohort) * 100 if cohort else None
    summary["coverage_delta_consistent"] = (abs(coverage - actual_coverage) <= 1e-8 if finite(coverage) and finite(actual_coverage) else None)
    if summary["coverage_delta_consistent"] is not True:
        checks["coverage_drop_pp"] = check(None, spec["max_coverage_drop_pp"], "AT_MOST")
        summary.update(status=point_status(checks), all_point_constraints_met=all_checks(checks.values()))
    return summary, (cohort, base_filled, candidate_filled)


def generate(spec, evidence, scoped_results, sources):
    policy = evidence["execution"]["portfolio_validation"].get(KEY)
    result = {"schema_version": "hengce.quant.paired-window-summary.v1", "status": "NOT_CONFIGURED", "arms": {},
              "policy_sha256": digest(policy) if policy is not None else None, "protocol_sha256": digest(spec),
              "research_only": True, "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False,
              "adoption_interval_validated": False, "source_authenticity": "DECLARATIONS_ONLY",
              "limitations": ["WINDOWS_AND_EVENTS_ARE_NOT_INDEPENDENT_REPLICATIONS", "NO_POOLED_RETURN_OR_AVERAGE_OF_DIFFERENT_HORIZONS",
                              "CONDITIONAL_INTERVAL_NOT_A_JOINT_OR_FAMILY_WISE_ADOPTION_INTERVAL", "SOURCES_CAPACITY_AND_GENERALIZATION_NOT_AUTHENTICATED"]}
    if policy is None:
        return result
    validate_policy(policy)
    require(type(spec["min_rolling_windows"]) is int and 3 <= spec["min_rolling_windows"] <= 6, "跨窗口汇总仅支持原3～6个滚动窗口")
    names = ["rolling_" + str(index + 1) for index in range(spec["min_rolling_windows"])] + ["fixed_time_holdout", "independent_security_holdout"]
    require(set(scoped_results) == set(sources) == set(names), "跨窗口汇总必须保留全部预注册窗口，不选最好结果")
    thresholds = {key: spec[key] for _, key, _ in METRICS.values()}
    require(all(finite(value) and value >= 0 for value in thresholds.values()) and thresholds["min_excess_improvement_pp"] > 0,
            "跨窗口只接受原协议有界非负风险阈值及正改善阈值")
    result["thresholds"] = thresholds
    for arm in ARMS[1:]:
        windows, all_keys, base_keys, candidate_keys, reasons = {}, set(), set(), set(), []
        complete_support = True
        for name in names:
            row, identities = window(spec, name, scoped_results[name], sources[name], arm)
            windows[name] = row
            for metric, checked in row["checks"].items():
                if checked["status"] != "MET":
                    reasons.append(name + ":POINT:" + metric + ":" + checked["status"])
            if row["all_support_constraints_met"] is not True:
                reasons.append(name + ":" + row["support_status"])
            if identities is None:
                complete_support = False
            else:
                cohort, filled_base, filled_candidate = identities
                all_keys.update(cohort)
                base_keys.update(filled_base)
                candidate_keys.update(filled_candidate)
        ranges = {}
        for metric in METRICS:
            values = [row["checks"][metric]["value"] for row in windows.values()]
            ranges[metric] = {"complete_windows": sum(value is not None for value in values), "required_windows": len(names),
                              "min": min(values) if all(value is not None for value in values) else None,
                              "max": max(values) if all(value is not None for value in values) else None}
        checks = [checked for row in windows.values() for checked in row["checks"].values()]
        source_checks = [check(1 if row["all_support_constraints_met"] is True else 0 if row["all_support_constraints_met"] is False else None, 1, "AT_LEAST") for row in windows.values()]
        result["arms"][arm] = {"decision": "NOT_ADOPTED", "windows": windows,
            "all_window_point_constraints_met": all_checks(checks), "all_window_support_constraints_met": all_checks(source_checks),
            "observed_ranges_pp": ranges, "unique_support": ({"frozen": counts(all_keys), "baseline_filled": counts(base_keys), "candidate_filled": counts(candidate_keys)} if complete_support else None),
            "unique_support_is_independent_sample_size": False,
            "reasons": reasons + ["JOINT_INTERVAL_DEPENDENCE_AND_MULTIPLICITY_NOT_VALIDATED", "SOURCES_AND_CAPACITY_NOT_AUTHENTICATED"],
            "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False}
    components = [arm for arm in ARMS[1:3] if result["arms"][arm]["all_window_point_constraints_met"] is not True
                  or result["arms"][arm]["all_window_support_constraints_met"] is not True]
    result["arms"]["D_COMBINED"]["components_not_point_supported"] = components
    if components:
        result["arms"]["D_COMBINED"]["reasons"].append("COMPONENT_POINT_CONSTRAINTS_OR_SUPPORT_NOT_MET")
    dates = {name: set(scoped_results[name]["report"]["sessions"][1:]) for name in names}
    securities = {name: set(scoped_results[name]["scope"]["security_ids"]) for name in names}
    months = {}
    for name in names:
        try:
            months[name] = {key[1][:7] for key in opportunities(sources[name]["arms"][ARMS[0]])}
        except (ValueError, TypeError, KeyError, OverflowError):
            months[name] = None
    result.update(status="ALL_WINDOWS_DIAGNOSTIC_ONLY", required_scopes=names,
        scope_return_days=sum(map(len, dates.values())), unique_calendar_return_days=len(set().union(*dates.values())),
        overlaps=[{"left": left, "right": right, "shared_return_dates": len(dates[left] & dates[right]),
                   "shared_securities": len(securities[left] & securities[right]),
                   "shared_observation_months": len(months[left] & months[right]) if months[left] is not None and months[right] is not None else None}
                  for left, right in combinations(names, 2)])
    return result
