"""E2 development-only payoff estimates and explicit scenario/cost accounting."""

import json
import math
import re
from collections import defaultdict

from register_research_protocol import canonical, checksum, day, number, require, text

SCENARIOS = ("WIN", "LOSS", "UNRESOLVED", "UNFILLED")


def fit_payoffs(rows, config):
    require(isinstance(config, dict), "收益配置缺失")
    cutoff = day(config.get("development_label_end"))
    horizon = config.get("horizon")
    require(type(horizon) is int and horizon in (5, 10, 20), "收益周期无效")
    text(config.get("outcome_definition"), "收益事件定义")
    require(config.get("return_basis") == "GROSS_PCT_FROM_EXECUTABLE_ENTRY", "仅接受实际可执行进入价的成本前百分比收益")
    require(config.get("slippage_treatment", "ADDITIONAL_ASSUMED_SLIPPAGE")
            in ("ADDITIONAL_ASSUMED_SLIPPAGE", "ALREADY_IN_RECEIPT_PRICES"), "盈亏模型滑点口径无效")
    for key, minimum in (("min_events", 20), ("min_securities", 10)):
        require(type(config.get(key)) is int and config[key] >= minimum, "收益样本门槛不足")
    require(isinstance(rows, list) and bool(rows), "开发区收益样本为空")
    seen, by_scenario = set(), defaultdict(list)
    for row in rows:
        require(row.get("partition") == "development", "仅允许开发区估计盈亏幅度")
        require(type(row.get("security_id")) is int and row["security_id"] > 0, "标的身份无效")
        observed, labelled = day(row.get("observation_date")), day(row.get("label_date"))
        require(observed < labelled <= cutoff, "收益标签晚于开发区截止或不晚于观察日")
        require(row.get("horizon") == horizon, "不得混合收益周期")
        identity = (row["security_id"], row["observation_date"], horizon)
        require(identity not in seen, "重复收益样本")
        seen.add(identity)
        scenario = row.get("scenario")
        require(scenario in SCENARIOS, "结果必须区分盈利/亏损/未触发/未成交")
        value = row.get("gross_return_pct")
        number(value, "gross_return_pct", minimum=-100)
        require(scenario != "WIN" or value > 0, "盈利类别须为正收益")
        require(scenario != "LOSS" or value < 0, "亏损类别须为负收益")
        require(scenario != "UNFILLED" or value == 0, "未成交只能计现金零收益")
        by_scenario[scenario].append(row)
    model = {"schema_version": "hengce.quant.research-payoffs.v1", "research_only": True, "formal_allowed": False,
             "config": json.loads(canonical(config)), "development_data_sha256": checksum(canonical(sorted(
                 rows, key=lambda row: (row["security_id"], row["observation_date"]))).encode("utf-8")), "scenarios": {}}
    for scenario in SCENARIOS:
        members = by_scenario[scenario]
        by_security = defaultdict(list)
        for row in members:
            by_security[row["security_id"]].append(row["gross_return_pct"])
        sufficient = len(members) >= config["min_events"] and len(by_security) >= config["min_securities"]
        mean = None
        if scenario == "UNFILLED":
            mean = 0  # Cash result is an accounting identity, not an estimated missing payoff.
        elif sufficient:
            mean = sum(sum(values) / len(values) for values in by_security.values()) / len(by_security)
            require(math.isfinite(mean), "收益均值溢出")
        model["scenarios"][scenario] = {"events": len(members), "securities": len(by_security),
                                          "mean_gross_pct": mean,
                                          "status": "CASH_IDENTITY" if scenario == "UNFILLED" else
                                          "DESCRIPTIVE_ONLY" if sufficient else "INSUFFICIENT_SUPPORT"}
    model["model_sha256"] = checksum(canonical(model).encode("utf-8"))
    return model


def expected_value(model, probabilities, observation_date, round_trip_cost_pct, slippage_pct):
    require(checksum(canonical({key: value for key, value in model.items() if key != "model_sha256"}).encode("utf-8"))
            == model.get("model_sha256"), "收益模型指纹不一致")
    require(day(observation_date) > day(model["config"]["development_label_end"]), "不能使用被评价区收益估计盈亏幅度")
    require(isinstance(probabilities, dict) and set(probabilities) == set(SCENARIOS), "必须明确全部四种结果概率")
    for value in probabilities.values():
        number(value, "scenario probability")
        require(value <= 1, "概率超出1")
    require(abs(sum(probabilities.values()) - 1) <= 1e-9, "四种概率之和必须为1，不得丢掉未触发或未成交")
    number(round_trip_cost_pct, "round_trip_cost_pct")
    number(slippage_pct, "slippage_pct")
    missing = [key for key in SCENARIOS if probabilities[key] > 0
               and model["scenarios"][key]["mean_gross_pct"] is None]
    result = {"research_only": True, "formal_allowed": False, "status": "INSUFFICIENT_PAYOFF_SUPPORT" if missing else "DESCRIPTIVE_ONLY",
              "missing_scenarios": missing, "expected_gross_pct": None, "expected_cost_pct": None,
              "expected_net_pct": None, "buy_allowed": False}
    if missing:
        return result
    gross = sum(probabilities[key] * (model["scenarios"][key]["mean_gross_pct"] or 0) for key in SCENARIOS)
    additional_slippage = slippage_pct if model["config"].get("slippage_treatment", "ADDITIONAL_ASSUMED_SLIPPAGE") == "ADDITIONAL_ASSUMED_SLIPPAGE" else 0
    cost = (1 - probabilities["UNFILLED"]) * (round_trip_cost_pct + additional_slippage)
    require(math.isfinite(gross) and math.isfinite(cost) and math.isfinite(gross - cost), "期望收益溢出")
    result.update(expected_gross_pct=gross, expected_cost_pct=cost, expected_net_pct=gross - cost)
    return result


def group_evidence(signals):
    """Deduplicate evidence and expose correlated information groups. Does not multiply likelihoods."""
    groups, identities = defaultdict(list), {}
    for signal in signals:
        for key in ("evidence_id", "information_group", "source_sha256"):
            text(signal.get(key), key)
        require(re.fullmatch(r"[a-f0-9]{64}", signal["source_sha256"]), "信号原始来源指纹无效")
        require(type(signal.get("security_id")) is int and signal["security_id"] > 0, "信号标的ID无效")
        require(day(signal.get("source_date")) <= day(signal.get("observation_date")), "信号来源晚于观察日")
        require(type(signal.get("direction")) is int and signal["direction"] in (-1, 0, 1), "信号方向无效")
        identity = (signal["security_id"], signal["evidence_id"])
        body = canonical(signal)
        if identity in identities:
            require(identities[identity] == body, "同一证据ID内容冲突；跨日重复须保留原观察身份")
            continue
        identities[identity] = body
        key = (signal["security_id"], signal["observation_date"], signal["information_group"])
        groups[key].append(signal)
    return [{"security_id": key[0], "observation_date": key[1], "information_group": key[2],
             "evidence_count": len(values), "conflicting_directions": -1 in {row["direction"] for row in values}
             and 1 in {row["direction"] for row in values}, "independent_evidence_count": None,
             "note": "组内及跨组独立性均未验证；不相乘似然，不自动加分。"}
            for key, values in sorted(groups.items())]
