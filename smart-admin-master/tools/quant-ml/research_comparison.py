"""Paired receipt diagnostics from sealed source runs. Not a portfolio backtest or adoption report."""

import random
from collections import defaultdict

from register_research_protocol import canonical, checksum, day, number, require
from research_calibration import quantile
from research_labels import build, delta, sourced

ARMS = ("A_BASELINE", "B_CALIBRATION_EV", "C_KRONOS", "D_COMBINED")


def stock_mean(rows):
    stocks = defaultdict(list)
    for row in rows:
        stocks[row["security_id"]].append(row["delta_pct"])
    return sum(sum(values) / len(values) for values in stocks.values()) / len(stocks) if stocks else None


def paired_summary(rows, expected_count, config):
    months = defaultdict(list)
    stocks = defaultdict(list)
    for row in rows:
        months[row["observation_date"][:7]].append(row)
        stocks[row["security_id"]].append(row)
    result = {"planned": expected_count, "paired": len(rows), "coverage": len(rows) / expected_count,
              "securities": len(stocks), "months": len(months), "status": "INSUFFICIENT_SUPPORT",
              "event_mean_delta_pct": sum(row["delta_pct"] for row in rows) / len(rows) if rows else None,
              "security_equal_delta_pct": stock_mean(rows), "month_equal_delta_pct": None,
              "security_block_interval_pct": None, "month_block_interval_pct": None}
    if months:
        result["month_equal_delta_pct"] = sum(stock_mean(block) for block in months.values()) / len(months)
    if len(rows) < config["min_events"] or len(stocks) < config["min_securities"] or len(months) < config["min_months"]:
        return result
    stock_values = [stock_mean(stocks[key]) for key in sorted(stocks)]
    month_values = [stock_mean(months[key]) for key in sorted(months)]
    for name, values in (("security", stock_values), ("month", month_values)):
        random_state = random.Random(config["seed"])
        draws = [sum(values[random_state.randrange(len(values))] for _ in values) / len(values)
                 for _ in range(config["resamples"])]
        result[name + "_block_interval_pct"] = [quantile(draws, 0.025), quantile(draws, 0.975)]
    result["status"] = "DESCRIPTIVE_ONLY"
    return result


def generate(spec, evidence, records, implementation, partition):
    require(partition in spec["partitions"], "配对报告分区无效")
    config = evidence["execution"].get("comparison_report")
    require(isinstance(config, dict) and config.get("interval_method") == "SEPARATE_SECURITY_AND_MONTH_BLOCKS",
            "协议未冻结配对诊断规则")
    require(type(config.get("seed")) is int and type(config.get("resamples")) is int
            and 500 <= config["resamples"] <= 2000, "配对抽样参数无效")
    for key, minimum in (("min_events", spec["min_events_per_arm"]), ("min_securities", spec["min_securities_per_arm"]), ("min_months", 5)):
        require(type(config.get(key)) is int and config[key] >= minimum, "配对诊断门槛低于协议")
    require(set(records) == set(ARMS), "基线及B/C/D来源运行记录必须齐全")
    protocol_id = checksum(canonical(spec).encode("utf-8"))
    expected = {(row["security_id"], row["observation_date"]): row for row in evidence["observations"]["rows"]
                if row["partition"] == partition}
    require(bool(expected), "冻结分区无观察样本")
    by_arm, cases_by_arm, bases = {}, {}, set()
    for arm in ARMS:
        record = records[arm]
        require(record["request"]["protocol_sha256"] == protocol_id and record["request"]["operation"] == "build-labels"
                and record["request"]["implementation"] == implementation, "配对来源协议/实现/操作不一致")
        inputs = record["request"]["inputs"]
        require(inputs.get("partition") == partition and inputs.get("arm_id") == arm, "配对来源未绑定同一分区及方案身份")
        raw = {(row["security_id"], row["observation_date"]): row for row in inputs["cases"]}
        labelled = {(row["security_id"], row["observation_date"]): row for row in record["result"]["labels"]}
        require(len(raw) == len(inputs["cases"]) and len(labelled) == len(record["result"]["labels"])
                and set(raw) == set(labelled) == set(expected), "配对来源漏选/重复/增加样本")
        parameter_hash = checksum(canonical(evidence["variants"]["arms"][arm]["parameters"]).encode("utf-8"))
        for key, case in raw.items():
            execution = case.get("execution_evidence")
            if execution is not None:
                receipt = sourced(execution, "receipt")
                require(receipt.get("arm_id") == arm and receipt.get("parameters_sha256") == parameter_hash,
                        "成交回执未绑定该方案冻结参数")
                bases.add(receipt.get("basis"))
            # Recompute the sealed label from the stored raw source instead of accepting manually supplied returns.
            rebuilt = build(expected[key], case.get("market_evidence"), execution, evidence["execution"]["label_builder"],
                            spec["evidence"]["execution"]["sha256"], case.get("benchmark_evidence"))
            require(rebuilt == labelled[key], "配对标签与原始行情/回执重新计算不一致")
        by_arm[arm], cases_by_arm[arm] = labelled, raw
    require(len(bases) <= 1, "实际成交与模拟回执不得混为同口径对照")
    comparisons = {}
    for arm in ARMS[1:]:
        pairs, unknown, unfilled = [], 0, {"baseline": 0, "candidate": 0}
        benchmarks = []
        for key in sorted(expected):
            baseline, candidate = by_arm["A_BASELINE"][key], by_arm[arm][key]
            market_hashes = {cases_by_arm[name][key]["market_evidence"]["bars_sha256"]
                             for name in ARMS if cases_by_arm[name][key].get("market_evidence") is not None}
            require(len(market_hashes) <= 1, "四组未使用同一原始行情")
            unfilled["baseline"] += baseline["payoff_scenario"] == "UNFILLED"
            unfilled["candidate"] += candidate["payoff_scenario"] == "UNFILLED"
            if baseline["actual_trade_net_return_pct"] is None or candidate["actual_trade_net_return_pct"] is None:
                unknown += 1
                continue
            row = {"security_id": key[0], "observation_date": key[1],
                   "delta_pct": candidate["actual_trade_net_return_pct"] - baseline["actual_trade_net_return_pct"]}
            pairs.append(row)
            sources = [cases_by_arm[name][key].get("benchmark_evidence") for name in ARMS]
            if all(source is not None for source in sources):
                hashes = set()
                for source in sources:
                    require(day(source.get("membership_known_date")) <= day(key[1]), "行业基准归属晚于观察日")
                    levels = sourced(source, "levels")
                    observation = expected[key]
                    for value in (observation["entry_date"], observation["label_dates"][str(baseline["horizon"])]):
                        number(levels.get(value), "行业基准值", strictly_positive=True)
                    number(delta(levels[observation["label_dates"][str(baseline["horizon"])]], levels[observation["entry_date"]]),
                           "行业基准收益", minimum=-100)
                    hashes.add(source["levels_sha256"])
                require(len(hashes) == 1, "四组行业基准不一致")
                benchmarks.append(row)
        summary = paired_summary(pairs, len(expected), config)
        summary.update(unknown_pairs=unknown, unfilled=unfilled, benchmark_supported_pairs=len(benchmarks),
                       primary_metric_status="SAME_BENCHMARK_PAIRED_EVENT_ONLY" if len(benchmarks) == len(expected) else "INCOMPLETE_BENCHMARK_OR_RECEIPTS",
                       paired_industry_excess_delta_pct=summary["event_mean_delta_pct"] if len(benchmarks) == len(expected) else None,
                       formal_allowed=False)
        comparisons[arm] = summary
    return {"schema_version": "hengce.quant.paired-receipt-diagnostic.v1", "protocol_sha256": protocol_id,
            "partition": partition, "comparisons": comparisons, "research_only": True,
            "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False,
            "missing_evidence": ["完整滚动与独立标的留出报告", "真实组合仓位/现金净值及最大回撤/尾部风险",
                                 "换手/容量与全部可成交约束", "原始数据与特征来源真实性审核"],
            "note": "同一机会集合的实际回执事件诊断；未知保留原分母，现金仍对照同一基准。区间仅分别按标的/月分块，不是联合置信证明。"}
