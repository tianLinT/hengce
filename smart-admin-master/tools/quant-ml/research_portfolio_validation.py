"""Pre-registered portfolio windows. No overlapping label pooling or automatic promotion."""

from decimal import Decimal

from register_research_protocol import day, require
from research_portfolio import ARMS, digest, generate_scoped
import research_portfolio_uncertainty as uncertainty
import research_window_summary as window_summary
import research_joint_inference as joint_inference


def scopes(spec, evidence):
    config = evidence["execution"].get("portfolio_validation")
    require(isinstance(config, dict) and config.get("window_policy") == "PURGED_NONOVERLAPPING_WITH_SECURITY_HOLDOUT"
            and config.get("initial_book_policy") == "EMPTY_RESET_PER_SCOPE", "须冻结窗口隔离和独立起始账本政策")
    require(type(spec.get("min_rolling_windows")) is int and 3 <= spec["min_rolling_windows"] <= 6, "本批仅支持3～6个滚动窗口")
    required = ["rolling_" + str(index + 1) for index in range(spec["min_rolling_windows"])] + ["fixed_time_holdout", "independent_security_holdout"]
    windows = config.get("scopes")
    require(isinstance(windows, list) and len(windows) <= 8 and len(windows) == len(required), "预注册窗口数量不一致或超过8项")
    by_name = {}
    available_ids = {row["security_id"] for row in evidence["observations"]["rows"] if row["partition"] == "final_holdout"}
    for window in windows:
        require(isinstance(window, dict) and window.get("name") in required and window["name"] not in by_name
                and window.get("partition") == "final_holdout", "窗口名称重复/缺失或非最终样本外分区")
        start, end, label_end = (day(window.get(key)) for key in ("start_date", "end_date", "label_end"))
        require(start <= end < label_end, "窗口日期不合法")
        ids = window.get("security_ids")
        require(isinstance(ids, list) and ids and all(type(identity) is int and identity in available_ids for identity in ids)
                and ids == sorted(set(ids)), "窗口标的清单重复/无效")
        by_name[window["name"]] = window
    temporal = [by_name[name] for name in required[:-1]]
    for previous, current in zip(temporal, temporal[1:]):
        require(previous["label_end"] < current["start_date"], "滚动/固定时间窗口标签重叠，不能当独立验证")
    held_ids = set(by_name["independent_security_holdout"]["security_ids"])
    used_ids = {identity for window in temporal for identity in window["security_ids"]}
    require(not held_ids & used_ids, "独立标的留出不能与其他窗口混用股票")
    return [by_name[name] for name in required]


def generate(spec, evidence, payload):
    windows = scopes(spec, evidence)
    joint_plan = joint_inference.compile_plan(spec, evidence)
    block_config = evidence["execution"]["portfolio_validation"].get("paired_date_blocks")
    if block_config is not None:
        uncertainty.validate_config(block_config)
    summary_policy = evidence["execution"]["portfolio_validation"].get(window_summary.KEY)
    if summary_policy is not None:
        window_summary.validate_policy(summary_policy)
    sources = payload.get("scope_inputs")
    require(isinstance(sources, dict) and set(sources) == {window["name"] for window in windows}, "必须保留全部冻结窗口，不能只交有利结果")
    results, used, bases, benchmark_levels, classification_records = {}, set(), set(), {}, {}
    for window in windows:
        source = sources[window["name"]]
        require(isinstance(source, dict), "窗口来源格式错误")
        report = generate_scoped(spec, evidence, source, window)
        bases.update(arm_source["basis"] for arm_source in source["arms"].values())
        require(len(bases) == 1, "不同窗口不能混用实际成交和模拟成交依据")
        if report["industry_benchmark"]["status"] == "COMPLETE_DESCRIPTIVE_ONLY":
            for row in source["industry_benchmark"]["rows"]:
                key, value = (row["industry_id"], row["date"]), Decimal(str(row["level"]))
                require(key not in benchmark_levels or benchmark_levels[key] == value, "不同窗口使用了冲突的同日行业指数")
                benchmark_levels[key] = value
        if "classification_bindings_sha256" in report.get("industry_attribution", {}):
            for row in source["industry_benchmark"]["industry_classifications"]:
                key, value = (row["security_id"], row["classification_id"]), digest(row)
                require(key not in classification_records or classification_records[key] == value,
                        "不同窗口使用了冲突的行业归属身份，不能重写同一来源记录")
                classification_records[key] = value
        selected = [row for row in evidence["observations"]["rows"] if row["partition"] == window["partition"]
                    and window["start_date"] <= row["observation_date"] <= window["end_date"] and row["security_id"] in window["security_ids"]]
        used.update((row["security_id"], row["observation_date"]) for row in selected)
        support = {"events": len(selected), "securities": len({row["security_id"] for row in selected}),
                   "months": len({row["observation_date"][:7] for row in selected})}
        filled_support = {}
        for arm in ARMS:
            filled = [row for row in source["arms"][arm]["opportunities"] if row["status"] == "FILLED"]
            filled_support[arm] = {"events": len(filled), "securities": len({row["security_id"] for row in filled}),
                                   "months": len({row["observation_date"][:7] for row in filled})}
        enough = support["events"] >= spec["min_events_per_arm"] and support["securities"] >= spec["min_securities_per_arm"] and support["months"] >= 5
        results[window["name"]] = {"scope": window, "support": support, "filled_support": filled_support,
                                   "support_status": "DESCRIPTIVE_ONLY" if enough else "INSUFFICIENT_SUPPORT",
                                   "report": report, "paired_date_blocks": uncertainty.analyze(report, block_config)}
    summary = window_summary.generate(spec, evidence, results, sources)
    joint_readiness = joint_inference.audit(spec, evidence, results, summary, payload.get("attempt_number"), joint_plan)
    arms = {}
    for arm in ARMS[1:]:
        reasons = []
        for name, scoped in results.items():
            if scoped["support_status"] == "INSUFFICIENT_SUPPORT":
                reasons.append(name + ":INSUFFICIENT_SUPPORT")
            if any(scoped["filled_support"][candidate][key] < minimum for candidate in ("A_BASELINE", arm)
                   for key, minimum in (("events", spec["min_events_per_arm"]), ("securities", spec["min_securities_per_arm"]), ("months", 5))):
                reasons.append(name + ":INSUFFICIENT_FILLED_SUPPORT")
            report = scoped["report"]
            for candidate in ("A_BASELINE", arm):
                review = report["arms"][candidate]["pretrade_review"]
                if review["status"] != "CHECKED_DECLARATIONS_ONLY":
                    reasons.append(name + ":PRETRADE:" + candidate + ":" + review["status"])
            if report["source_audit"]["status"] != "NORMALIZED_BINDINGS_CHECKED_ONLY":
                reasons.append(name + ":SOURCE_PROVENANCE:" + report["source_audit"]["status"])
            timeline = report.get("corporate_action_timeline", {})
            if timeline.get("status") not in (None, "NOT_CONFIGURED", "DECLARED_CONTRACTS_CHECKED_ONLY"):
                reasons.append(name + ":CORPORATE_TIMELINE:" + timeline["status"])
            registration = report.get("corporate_action_registration", {})
            if registration.get("status") not in (None, "NOT_CONFIGURED", "REGISTERED_LOTS_RECONCILED_ONLY"):
                reasons.append(name + ":CORPORATE_REGISTRATION:" + registration["status"])
            if report["industry_benchmark"]["status"] != "COMPLETE_DESCRIPTIVE_ONLY":
                reasons.append(name + ":INDUSTRY_BENCHMARK_INCOMPLETE")
            attribution = report.get("industry_attribution", {})
            if attribution.get("status") not in (None, "NOT_CONFIGURED", "EXPOSURE_ATTRIBUTION_DESCRIPTIVE_ONLY"):
                reasons.append(name + ":INDUSTRY_ATTRIBUTION:" + attribution["status"])
            if report["comparisons"][arm]["status"] == "INCOMPLETE":
                reasons.append(name + ":PORTFOLIO_INCOMPLETE")
            estimate = report["comparisons"][arm]["fixed_industry_basket_excess_delta_pp"]
            if estimate is not None and estimate < spec["min_excess_improvement_pp"]:
                reasons.append(name + ":POINT_ESTIMATE_BELOW_TARGET_NOT_A_CONFIDENCE_TEST")
            if report["comparisons"][arm]["tail_status"] != "DESCRIPTIVE_ONLY":
                reasons.append(name + ":TAIL_SUPPORT_INCOMPLETE")
            diagnostic = scoped["paired_date_blocks"]
            if diagnostic["status"] != "CONDITIONAL_PATH_DIAGNOSTIC_ONLY":
                reasons.append(name + ":PAIRED_DATE_BLOCKS:" + diagnostic["status"])
        # Conditional resampled return paths do not establish feasible trading or family-wise confidence.
        reasons.extend(["ADOPTION_INTERVAL_ASSUMPTIONS_AND_MULTIPLICITY_NOT_VALIDATED", "SOURCES_NOT_AUTHENTICATED"])
        if summary["status"] != "NOT_CONFIGURED":
            reasons.extend("PAIRED_WINDOW_SUMMARY:" + reason for reason in summary["arms"][arm]["reasons"])
        if joint_readiness["status"] != "NOT_CONFIGURED":
            reasons.extend("JOINT_INFERENCE:" + reason for reason in joint_readiness["reasons"])
        arms[arm] = {"decision": "NOT_ADOPTED", "reasons": reasons, "formal_allowed": False, "buy_allowed": False}
    unassigned = [{"security_id": row["security_id"], "observation_date": row["observation_date"], "reason": "PRE_REGISTERED_SCOPE_GAP_OR_SECURITY_FILTER"}
                  for row in evidence["observations"]["rows"] if row["partition"] == "final_holdout" and (row["security_id"], row["observation_date"]) not in used]
    return {"schema_version": "hengce.quant.portfolio-window-diagnostic.v1", "protocol_sha256": digest(spec),
            "scope_config_sha256": digest(evidence["execution"]["portfolio_validation"]), "scopes": results, "arms": arms,
            "paired_window_summary": summary,
            "joint_inference_readiness": joint_readiness,
            "unassigned_frozen_observations": unassigned, "research_only": True, "formal_allowed": False,
            "buy_allowed": False, "eligible_for_adoption": False,
            "note": "窗口和独立股票预先冻结，标签不重叠、每窗空仓重置；不拼成连续净值，不挑最好窗口，不作为可信样本外或正式晋级证明。"}
