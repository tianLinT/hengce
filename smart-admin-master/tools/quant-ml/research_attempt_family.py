"""Local trial budget shared by protocols that reuse the same final-holdout identities."""

import json
from pathlib import Path

from register_research_protocol import canonical, checksum, read_json, require

POLICY_KEYS = ("max_attempts", "primary_metric", "min_excess_improvement_pp", "min_brier_improvement",
               "max_drawdown_worsening_pp", "max_tail_loss_worsening_pp", "max_turnover_increase_pp",
               "max_coverage_drop_pp", "min_events_per_arm", "min_securities_per_arm", "min_rolling_windows",
               "round_trip_cost_pct", "slippage_pct", "entry_policy", "non_execution_policy",
               "uncertainty_method", "decision_if_inconclusive", "benchmark_definition")


def family_identity(evidence):
    heldout = [{key: row[key] for key in ("security_id", "observation_date", "label_dates")}
               for row in evidence["observations"]["rows"] if row["partition"] == "final_holdout"]
    require(bool(heldout), "试验家族缺少最终留出身份")
    heldout.sort(key=lambda row: (row["security_id"], row["observation_date"]))
    # Changing parameters, baseline, method names or protocol name must not reset the same holdout budget.
    return checksum(canonical(heldout).encode("utf-8"))


def load(path):
    envelope = read_json(path)
    require(envelope.get("schema_version") == "hengce.quant.research-family-record.v1", "家族记录版本无效")
    payload = envelope.get("payload")
    require(isinstance(payload, str) and checksum(payload.encode("utf-8")) == envelope.get("payload_sha256"),
            "家族记录checksum不一致")
    return json.loads(payload)


def create_or_check(path, content):
    payload = canonical(content)
    envelope = {"schema_version": "hengce.quant.research-family-record.v1", "payload": payload,
                "payload_sha256": checksum(payload.encode("utf-8"))}
    try:
        with path.open("x", encoding="utf-8") as stream:
            stream.write(canonical(envelope))
    except FileExistsError:
        require(load(path) == content, "家族记录已冻结，不能覆盖")


def reserve(output, spec, evidence, attempt, run_id):
    family = family_identity(evidence)
    root = Path(output) / "experiment-families" / family
    root.mkdir(parents=True, exist_ok=True)
    design = {key: checksum(canonical(evidence["execution"][key]).encode("utf-8")) if key in evidence["execution"] else None
              for key in ("portfolio_ledger", "portfolio_benchmark", "portfolio_validation", "portfolio_source_audit", "portfolio_pretrade")}
    if "portfolio_corporate_timeline" in evidence["execution"]:
        design["portfolio_corporate_timeline"] = checksum(canonical(evidence["execution"]["portfolio_corporate_timeline"]).encode("utf-8"))
    if "portfolio_corporate_registration" in evidence["execution"]:
        design["portfolio_corporate_registration"] = checksum(canonical(evidence["execution"]["portfolio_corporate_registration"]).encode("utf-8"))
    if "portfolio_industry_attribution" in evidence["execution"]:
        design["portfolio_industry_attribution"] = checksum(canonical(evidence["execution"]["portfolio_industry_attribution"]).encode("utf-8"))
    policy = {"family_sha256": family, "policy": {key: spec[key] for key in POLICY_KEYS}, "portfolio_design_sha256": design}
    policy_path = root / "policy.json"
    if policy_path.exists():
        require(load(policy_path) == policy, "家族评价规则已冻结，不能提高次数或放宽阈值重试同一留出")
    else:
        create_or_check(policy_path, policy)
    require(type(attempt) is int and 1 <= attempt <= policy["policy"]["max_attempts"], "家族尝试次数超出上限")
    reservation = {"family_sha256": family, "attempt_number": attempt, "run_id": run_id,
                   "protocol_sha256": checksum(canonical(spec).encode("utf-8"))}
    target = root / (str(attempt) + ".json")
    if target.exists():
        require(load(target) == reservation, "该尝试序号已绑定其他输入，不能替换失败报告")
        return family
    if attempt > 1:
        previous = root / (str(attempt - 1) + ".json")
        require(previous.exists(), "家族尝试序号必须连续")
        old = load(previous)
        require(old.get("family_sha256") == family and old.get("attempt_number") == attempt - 1,
                "前一尝试家族身份不一致")
    create_or_check(target, reservation)
    return family
