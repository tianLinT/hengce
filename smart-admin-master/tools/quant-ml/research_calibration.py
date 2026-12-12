"""E1 offline research estimator. No DB, UI, strategy mutation, or production permission."""

import math
import random
import json
import re
from collections import defaultdict

from register_research_protocol import canonical, checksum, day, number, require

EVENTS = {"DIRECTION_POSITIVE", "INDUSTRY_EXCESS_POSITIVE", "TARGET_BEFORE_STOP"}


def validate_rows(rows, event, horizon):
    require(event in EVENTS and type(horizon) is int and horizon in (5, 10, 20), "事件/周期不支持")
    require(isinstance(rows, list) and bool(rows), "评价样本为空")
    seen = set()
    for row in rows:
        require(isinstance(row, dict) and type(row.get("security_id")) is int and row["security_id"] > 0, "标的ID无效")
        observed, labelled = day(row.get("observation_date")), day(row.get("label_date"))
        require(labelled > observed, "标签必须晚于观察日")
        require(row.get("event") == event and row.get("horizon") == horizon, "不得混合成功事件或观察周期")
        require(type(row.get("outcome")) is int and row["outcome"] in (0, 1), "二元事件必须明确为0/1；未知/未触发不能静默当0")
        number(row.get("signal"), "signal", minimum=-1e100)
        require(isinstance(row.get("strata", {}), dict), "分层字段必须为对象")
        identity = (row["security_id"], row["observation_date"], event, horizon)
        require(identity not in seen, "重复样本不能多次累计")
        seen.add(identity)


def regularized_rate(rows, alpha, beta):
    by_security = defaultdict(list)
    for row in rows:
        by_security[row["security_id"]].append(row["outcome"])
    # Each security contributes one mean, not one independent trial per repeated event.
    success_mass = sum(sum(values) / len(values) for values in by_security.values())
    return (alpha + success_mass) / (alpha + beta + len(by_security))


def quantile(values, ratio):
    ordered = sorted(values)
    index = (len(ordered) - 1) * ratio
    low = int(index)
    high = min(low + 1, len(ordered) - 1)
    return ordered[low] + (ordered[high] - ordered[low]) * (index - low)


def block_interval(rows, alpha, beta, dimension, seed):
    groups = defaultdict(list)
    for row in rows:
        key = row["security_id"] if dimension == "security" else row["observation_date"][:7]
        groups[key].append(row)
    groups = [groups[key] for key in sorted(groups)]
    rng = random.Random(seed)
    values = []
    for _ in range(500):
        sampled = []
        for draw in range(len(groups)):
            block = groups[rng.randrange(len(groups))]
            # Resampled securities are separate bootstrap units; preserve whole event blocks.
            sampled.extend(dict(row, security_id=draw) if dimension == "security" else row for row in block)
        values.append(regularized_rate(sampled, alpha, beta))
    return [quantile(values, 0.025), quantile(values, 0.975)]


def fit(rows, config):
    """Fit fixed bins on calibration data; prior is frozen from development data only."""
    require(isinstance(config, dict), "配置缺失")
    event, horizon = config.get("event"), config.get("horizon")
    validate_rows(rows, event, horizon)
    rows = sorted(rows, key=lambda row: (row["security_id"], row["observation_date"]))
    prior = config.get("prior")
    require(isinstance(prior, dict) and prior.get("source") == "DEVELOPMENT_ONLY", "先验必须来自独立开发区")
    alpha, beta = prior.get("alpha"), prior.get("beta")
    number(alpha, "alpha", strictly_positive=True)
    number(beta, "beta", strictly_positive=True)
    require(math.isfinite(alpha + beta), "先验强度溢出")
    require(day(prior.get("label_end")) < min(day(row["observation_date"]) for row in rows), "先验标签与校准区重叠")
    edges = config.get("bin_edges")
    require(isinstance(edges, list) and 2 <= len(edges) <= 21, "需预注册2～21个分箱边界")
    for value in edges:
        number(value, "bin edge", minimum=-1e100)
    require(edges == sorted(set(edges)), "分箱边界重复或倒序")
    for key, minimum in (("min_events", 20), ("min_securities", 10), ("min_months", 5)):
        require(type(config.get(key)) is int and config[key] >= minimum, "样本门槛不足：" + key)
    require(type(config.get("seed")) is int, "需固定随机种子")
    require(all(edges[0] <= row["signal"] <= edges[-1] for row in rows), "信号超出冻结分箱边界")
    config_json = canonical(config)
    model = {"schema_version": "hengce.quant.research-calibration.v1", "research_only": True,
             "formal_allowed": False, "config": json.loads(config_json),
             "config_sha256": checksum(config_json.encode("utf-8")),
             "calibration_data_sha256": checksum(canonical(rows).encode("utf-8")),
             "calibration_label_end": max(row["label_date"] for row in rows),
             "prior_probability": alpha / (alpha + beta), "bins": []}
    for index in range(len(edges) - 1):
        members = [row for row in rows if bin_index(row["signal"], edges) == index]
        security_count = len({row["security_id"] for row in members})
        month_count = len({row["observation_date"][:7] for row in members})
        sufficient = (len(members) >= config["min_events"] and security_count >= config["min_securities"]
                      and month_count >= config["min_months"])
        item = {"events": len(members), "securities": security_count, "months": month_count,
                "raw_hit_rate": sum(row["outcome"] for row in members) / len(members) if members else None,
                "regularized_research_rate": regularized_rate(members, alpha, beta),
                "probability": None, "status": "INSUFFICIENT_SUPPORT",
                "security_block_interval": None, "month_block_interval": None}
        if sufficient:
            item.update(status="RESEARCH_ESTIMATE", probability=item["regularized_research_rate"],
                        security_block_interval=block_interval(members, alpha, beta, "security", config["seed"]),
                        month_block_interval=block_interval(members, alpha, beta, "month", config["seed"]))
        model["bins"].append(item)
    model["note"] = "标的等权平滑估计；两个整块重抽样区间仅为历史诊断，不是独立伯努利后验可信区间或未来胜率。"
    model["model_sha256"] = checksum(canonical(model).encode("utf-8"))
    return model


def bin_index(signal, edges):
    for index in range(len(edges) - 1):
        if edges[index] <= signal < edges[index + 1] or index == len(edges) - 2 and signal == edges[-1]:
            return index
    return None


def equal_group_mean(pairs, value, dimension):
    grouped = defaultdict(list)
    for row, probability in pairs:
        key = row["security_id"] if dimension == "security" else row["observation_date"][:7]
        grouped[key].append(value(row, probability))
    return sum(sum(items) / len(items) for items in grouped.values()) / len(grouped) if grouped else None


def summary(pairs, all_rows, config, prior):
    count = len(pairs)
    result = {"total": len(all_rows), "scored": count, "coverage": count / len(all_rows),
              "securities": len({row["security_id"] for row, _ in pairs}),
              "months": len({row["observation_date"][:7] for row, _ in pairs}),
              "status": "INSUFFICIENT_SUPPORT", "brier": None, "log_loss": None,
              "security_equal_brier": None, "month_equal_brier": None,
              "security_equal_prior_brier": None, "month_equal_prior_brier": None,
              "prior_brier_on_same_samples": None,
              "prior_brier_on_all_samples": sum((prior - row["outcome"]) ** 2 for row in all_rows) / len(all_rows)}
    if not pairs:
        return result
    error = lambda row, p: (p - row["outcome"]) ** 2
    baseline_error = lambda row, p: (prior - row["outcome"]) ** 2
    result["brier"] = sum(error(row, p) for row, p in pairs) / count
    result["prior_brier_on_same_samples"] = sum(baseline_error(row, p) for row, p in pairs) / count
    result["log_loss"] = -sum(row["outcome"] * math.log(max(1e-15, min(1 - 1e-15, p)))
                              + (1 - row["outcome"]) * math.log(max(1e-15, min(1 - 1e-15, 1 - p)))
                              for row, p in pairs) / count
    for dimension in ("security", "month"):
        result[dimension + "_equal_brier"] = equal_group_mean(pairs, error, dimension)
        result[dimension + "_equal_prior_brier"] = equal_group_mean(pairs, baseline_error, dimension)
    if count >= config["min_events"] and result["securities"] >= config["min_securities"] and result["months"] >= config["min_months"]:
        result["status"] = "DESCRIPTIVE_ONLY"
    return result


def stratum(row, dimension):
    metadata = row.get("strata", {}).get(dimension)
    if not isinstance(metadata, dict):
        return "UNKNOWN", "SOURCE_MISSING"
    try:
        source_date = day(metadata.get("source_date"))
    except (ValueError, TypeError):
        return "UNKNOWN", "SOURCE_DATE_MISSING_OR_INVALID"
    if source_date > day(row["observation_date"]):
        return "UNKNOWN", "SOURCE_AFTER_OBSERVATION"
    if not isinstance(metadata.get("source_sha256"), str) or not re.fullmatch(r"[a-f0-9]{64}", metadata["source_sha256"]):
        return "UNKNOWN", "SOURCE_CHECKSUM_MISSING"
    value = metadata.get("value")
    if not isinstance(value, str) or not value.strip() or value.strip() == "UNKNOWN":
        return "UNKNOWN", "VALUE_MISSING"
    return value.strip(), "FROZEN_SOURCE_DECLARED"


def evaluate(model, rows):
    """Evaluate after calibration labels end; never fit or update bins using test outcomes."""
    config = model["config"]
    require(checksum(canonical({key: value for key, value in model.items() if key != "model_sha256"}).encode("utf-8"))
            == model.get("model_sha256"), "校准模型指纹不一致")
    require(checksum(canonical(config).encode("utf-8")) == model["config_sha256"], "校准配置指纹不一致")
    validate_rows(rows, config["event"], config["horizon"])
    require(min(row["observation_date"] for row in rows) > model["calibration_label_end"], "评价区与校准标签重叠")
    pairs, excluded = [], defaultdict(int)
    for row in rows:
        index = bin_index(row["signal"], config["bin_edges"])
        if index is None:
            excluded["OUTSIDE_FROZEN_BINS"] += 1
            continue
        item = model["bins"][index]
        if item["probability"] is None:
            excluded["INSUFFICIENT_CALIBRATION_SUPPORT"] += 1
            continue
        pairs.append((row, item["probability"]))
    prior = model["prior_probability"]
    result = dict(summary(pairs, rows, config, prior), research_only=True, formal_allowed=False,
                  excluded=dict(excluded), reliability=[], strata=[])
    for index in range(len(config["bin_edges"]) - 1):
        group = [(row, p) for row, p in pairs if bin_index(row["signal"], config["bin_edges"]) == index]
        if group:
            result["reliability"].append({"bin": index, "events": len(group),
                                          "mean_estimate": sum(p for _, p in group) / len(group),
                                          "observed_rate": sum(row["outcome"] for row, _ in group) / len(group)})
    for dimension in ("industry", "market_regime", "size_bucket"):
        groups, scored, reasons = defaultdict(list), defaultdict(list), defaultdict(lambda: defaultdict(int))
        for row in rows:
            value, reason = stratum(row, dimension)
            groups[value].append(row)
            reasons[value][reason] += 1
        for row, probability in pairs:
            scored[stratum(row, dimension)[0]].append((row, probability))
        for value in sorted(groups):
            result["strata"].append(dict(summary(scored[value], groups[value], config, prior),
                                         dimension=dimension, value=value, source_reasons=dict(reasons[value]),
                                         formal_allowed=False))
    return result
