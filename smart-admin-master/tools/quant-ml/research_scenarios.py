"""Four-outcome fixed-bin research model. Does not turn binary win rates into four probabilities."""

import json
import math
from collections import Counter, defaultdict

from register_research_protocol import canonical, checksum, day, number, require
from research_calibration import bin_index, equal_group_mean
from research_expected_value import SCENARIOS


def verify_model(model):
    require(checksum(canonical({key: value for key, value in model.items() if key != "model_sha256"}).encode("utf-8"))
            == model.get("model_sha256"), "四结果模型指纹不一致")


def validate_rows(rows, horizon, labelled):
    require(type(horizon) is int and horizon in (5, 10, 20), "四结果周期无效")
    require(isinstance(rows, list) and bool(rows), "四结果样本为空")
    seen = set()
    for row in rows:
        require(isinstance(row, dict) and type(row.get("security_id")) is int and row["security_id"] > 0, "标的ID无效")
        day(row.get("observation_date"))
        require(row.get("horizon") == horizon, "四结果周期不能混合")
        number(row.get("signal"), "signal", minimum=-1e100)
        key = (row["security_id"], row["observation_date"], horizon)
        require(key not in seen, "重复四结果样本")
        seen.add(key)
        if labelled:
            require(day(row.get("label_date")) > day(row["observation_date"]), "标签不晚于观察日")
            require(row.get("scenario") in SCENARIOS, "未知结果不能静默变成亏损或未成交")
        else:
            require(set(row) <= {"security_id", "observation_date", "horizon", "signal", "label_date", "partition", "strata"},
                    "预测输入不得携带未来结果或收益字段")


def fit(rows, config):
    require(config.get("scenario_definition") == "RECEIPT_PAYOFF_V1", "四结果定义未冻结为成交回执口径")
    validate_rows(rows, config.get("horizon"), True)
    require(all(row.get("partition", "calibration") == "calibration" for row in rows), "四结果拟合仅接受校准区")
    rows = sorted(rows, key=lambda row: (row["security_id"], row["observation_date"]))
    prior = config.get("prior")
    require(isinstance(prior, dict) and prior.get("source") == "DEVELOPMENT_ONLY", "四结果先验须来自开发区")
    require(day(prior.get("label_end")) < min(day(row["observation_date"]) for row in rows), "四结果先验与校准区标签重叠")
    masses = prior.get("concentrations")
    require(isinstance(masses, dict) and set(masses) == set(SCENARIOS), "先验须包含全部四类质量")
    for value in masses.values():
        number(value, "prior concentration", strictly_positive=True)
    total_mass = sum(masses.values())
    require(math.isfinite(total_mass), "先验总强度溢出")
    edges = config.get("bin_edges")
    require(isinstance(edges, list) and 2 <= len(edges) <= 21, "四结果分箱边界缺失")
    for value in edges:
        number(value, "bin edge", minimum=-1e100)
    require(edges == sorted(set(edges)), "四结果分箱重复或倒序")
    for key, minimum in (("min_events", 20), ("min_securities", 10), ("min_months", 5)):
        require(type(config.get(key)) is int and config[key] >= minimum, "四结果支持门槛不足")
    require(all(bin_index(row["signal"], edges) is not None for row in rows), "校准信号超出冻结四结果分箱")
    model = {"schema_version": "hengce.quant.research-scenarios.v1", "config": json.loads(canonical(config)),
             "calibration_label_end": max(row["label_date"] for row in rows),
             "calibration_data_sha256": checksum(canonical(rows).encode("utf-8")),
             "prior_probabilities": {key: masses[key] / total_mass for key in SCENARIOS},
             "research_only": True, "formal_allowed": False, "bins": []}
    for index in range(len(edges) - 1):
        members = [row for row in rows if bin_index(row["signal"], edges) == index]
        stocks = defaultdict(list)
        for row in members:
            stocks[row["security_id"]].append(row["scenario"])
        counts = Counter(row["scenario"] for row in members)
        months = len({row["observation_date"][:7] for row in members})
        supported = len(members) >= config["min_events"] and len(stocks) >= config["min_securities"] and months >= config["min_months"]
        # One total contribution per stock, split between its observed categories.
        probabilities = {key: (masses[key] + sum(values.count(key) / len(values) for values in stocks.values()))
                         / (total_mass + len(stocks)) for key in SCENARIOS}
        require(all(math.isfinite(value) and value > 0 for value in probabilities.values()), "四结果估计数值无效")
        model["bins"].append({"events": len(members), "securities": len(stocks), "months": months,
                              "scenario_counts": {key: counts[key] for key in SCENARIOS},
                              "probabilities": probabilities if supported else None,
                              "status": "RESEARCH_ESTIMATE" if supported else "INSUFFICIENT_SUPPORT"})
    model["note"] = "标的等权先验平滑的四结果研究分布；少数/零出现类别保留先验质量，不代表真实成功概率已校准。"
    model["model_sha256"] = checksum(canonical(model).encode("utf-8"))
    return model


def predict(model, rows):
    verify_model(model)
    validate_rows(rows, model["config"]["horizon"], False)
    require(min(row["observation_date"] for row in rows) > model["calibration_label_end"], "预测日期与四结果校准标签重叠")
    results = []
    for row in rows:
        index = bin_index(row["signal"], model["config"]["bin_edges"])
        item = model["bins"][index] if index is not None else None
        results.append({"security_id": row["security_id"], "observation_date": row["observation_date"],
                        "horizon": row["horizon"], "bin": index,
                        "probabilities": dict(item["probabilities"]) if item and item["probabilities"] is not None else None,
                        "status": item["status"] if item else "OUTSIDE_FROZEN_BINS",
                        "research_only": True, "formal_allowed": False})
    return results


def evaluate(model, rows):
    validate_rows(rows, model["config"]["horizon"], True)
    require(all(row.get("partition", "final_holdout") == "final_holdout" for row in rows), "四结果评价只接受最终留出区")
    fields = {"security_id", "observation_date", "horizon", "signal"}
    predictions = predict(model, [{key: row[key] for key in fields} for row in rows])
    pairs = [(row, prediction["probabilities"]) for row, prediction in zip(rows, predictions) if prediction["probabilities"] is not None]
    result = {"research_only": True, "formal_allowed": False, "status": "INSUFFICIENT_SUPPORT", "total": len(rows),
              "scored": len(pairs), "coverage": len(pairs) / len(rows),
              "excluded": dict(Counter(item["status"] for item in predictions if item["probabilities"] is None)),
              "multiclass_brier": None, "log_loss": None, "security_equal_brier": None, "month_equal_brier": None,
              "prior_brier_on_same_samples": None, "prior_brier_on_all_samples": None, "reliability": []}
    def error(row, probabilities):
        return sum((probabilities[key] - int(row["scenario"] == key)) ** 2 for key in SCENARIOS)
    prior = model["prior_probabilities"]
    result["prior_brier_on_all_samples"] = sum(error(row, prior) for row in rows) / len(rows)
    if not pairs:
        return result
    result.update(multiclass_brier=sum(error(row, p) for row, p in pairs) / len(pairs),
                  log_loss=-sum(math.log(max(1e-15, p[row["scenario"]])) for row, p in pairs) / len(pairs),
                  prior_brier_on_same_samples=sum(error(row, prior) for row, _ in pairs) / len(pairs),
                  security_equal_brier=equal_group_mean(pairs, error, "security"),
                  month_equal_brier=equal_group_mean(pairs, error, "month"))
    for index in range(len(model["bins"])):
        group = [(row, p) for row, p in pairs if bin_index(row["signal"], model["config"]["bin_edges"]) == index]
        if group:
            for key in SCENARIOS:
                result["reliability"].append({"bin": index, "scenario": key, "events": len(group),
                                              "mean_estimate": sum(p[key] for _, p in group) / len(group),
                                              "observed_rate": sum(row["scenario"] == key for row, _ in group) / len(group)})
    config = model["config"]
    if len(pairs) >= config["min_events"] and len({row["security_id"] for row, _ in pairs}) >= config["min_securities"] and len({row["observation_date"][:7] for row, _ in pairs}) >= config["min_months"]:
        result["status"] = "DESCRIPTIVE_ONLY"
    result["brier_convention"] = "SUM_OF_FOUR_CLASS_SQUARED_ERRORS_NO_DIVISION_BY_FOUR"
    return result
