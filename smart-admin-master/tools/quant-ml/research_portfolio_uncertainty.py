"""Conditional paired calendar-block diagnostics; never an execution replay or adoption test."""

import hashlib
import math
import random

from register_research_protocol import canonical, day, number, require
from research_calibration import quantile
from research_comparison import ARMS


METHOD = "PAIRED_CIRCULAR_DATE_BLOCKS"
STATISTIC = "SAME_LENGTH_COMPOUNDED_NET_RETURN_DELTA_PP"
KEYS = {"method", "statistic", "resamples", "block_length_sessions", "seed", "confidence_level",
        "min_return_days", "min_block_equivalents"}


def validate_config(config):
    require(isinstance(config, dict) and set(config) == KEYS
            and config["method"] == METHOD and config["statistic"] == STATISTIC, "须完整冻结配对日期分块政策，不能混入未支持的统计口径")
    for key, low, high in (("resamples", 500, 2000), ("block_length_sessions", 20, 126),
                           ("seed", 0, 2 ** 32 - 1), ("min_return_days", 100, 999),
                           ("min_block_equivalents", 5, 40)):
        require(type(config[key]) is int and low <= config[key] <= high, "日期分块参数无效: " + key)
    number(config["confidence_level"], "confidence_level", minimum=.8)
    require(config["confidence_level"] <= .99, "描述区间名义水平不得超过0.99")
    require(config["min_return_days"] >= config["block_length_sessions"] * config["min_block_equivalents"],
            "最少收益日必须覆盖预注册的日期块容量")
    return config


def blocks(rng, count, length):
    """Circular blocks, trimmed to the original return count; all series use these same blocks."""
    result, remaining = [], count
    while remaining:
        take = min(length, remaining)
        result.append((rng.randrange(count), take))
        remaining -= take
    return result


def _series(report):
    dates = report["sessions"]
    require(isinstance(dates, list) and 2 <= len(dates) <= 1000
            and dates == sorted(set(dates)), "日期分块须保留完整有序共同交易日")
    for value in dates:
        day(value)
    initial = report["initial_cash_cny"]
    number(initial, "initial_cash_cny", strictly_positive=True)
    rows = {arm: (report["arms"][arm]["daily"],
                  "performance_nav_cny" if "performance_nav_cny" in report["arms"][arm]["daily"][0] else "nav_cny") for arm in ARMS}
    rows["INDUSTRY_BASKET"] = (report["industry_benchmark"]["daily"], "gross_benchmark_nav_cny")
    logs, point_returns = {}, {}
    for name, (daily, field) in rows.items():
        require(isinstance(daily, list) and [row["date"] for row in daily] == dates,
                "日期分块不能删除缺日或错配日期: " + name)
        values = [row[field] for row in daily]
        for value in values:
            number(value, name + ":NAV", strictly_positive=True)
        require(values[0] == initial, "首观察日必须为未入场的共同初始资金")
        logs[name] = [math.log(current / prior) for prior, current in zip(values, values[1:])]
        require(all(math.isfinite(value) for value in logs[name]), "日期分块收益超出有限范围")
        point_returns[name] = (values[-1] / initial - 1) * 100
    return logs, point_returns


def analyze(report, config):
    result = {"schema_version": "hengce.quant.portfolio-block-diagnostic.v1", "status": "NOT_CONFIGURED",
              "config": config, "return_days": None, "block_equivalents_floor": None,
              "requested_resamples": None, "completed_resamples": 0, "draw_schedule_sha256": None,
              "comparisons": {arm: {"point_delta_pp": None, "conditional_percentile_interval_pp": None} for arm in ARMS[1:]},
              "arm_excess": {arm: {"point_net_minus_gross_basket_pp": None, "conditional_percentile_interval_pp": None} for arm in ARMS},
              "research_only": True, "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False,
              "adoption_interval_validated": False, "execution_replay": False,
              "limitations": ["STATIONARITY_AND_DEPENDENCE_ASSUMPTIONS_NOT_VERIFIED", "BLOCK_CAPACITY_IS_NOT_INDEPENDENT_SAMPLE_SIZE",
                              "NO_STOCK_OR_INDUSTRY_GENERALIZATION", "NO_CROSS_WINDOW_OR_TRIAL_MULTIPLICITY_CORRECTION",
                              "RESAMPLED_RETURNS_ARE_NOT_FEASIBLE_EXECUTION_REPLAYS", "SOURCES_NOT_AUTHENTICATED"]}
    if config is None:
        return result
    validate_config(config)
    result["requested_resamples"] = config["resamples"]
    if (report["industry_benchmark"]["status"] != "COMPLETE_DESCRIPTIVE_ONLY"
            or any(report["arms"][arm]["status"] != "COMPLETE_DESCRIPTIVE_ONLY" for arm in ARMS)):
        result["status"] = "INCOMPLETE_COMMON_PATHS"
        return result
    logs, points = _series(report)
    count, length = len(logs[ARMS[0]]), config["block_length_sessions"]
    result.update(return_days=count, block_equivalents_floor=count // length)
    for arm in ARMS[1:]:
        result["comparisons"][arm]["point_delta_pp"] = points[arm] - points[ARMS[0]]
    for arm in ARMS:
        result["arm_excess"][arm]["point_net_minus_gross_basket_pp"] = points[arm] - points["INDUSTRY_BASKET"]
    if count < config["min_return_days"] or count // length < config["min_block_equivalents"]:
        result["status"] = "INSUFFICIENT_DATE_BLOCK_SUPPORT"
        return result
    # Prefix sums over two copies allow circular blocks without resampling NAV levels or individual trades.
    prefixes = {}
    for name, values in logs.items():
        prefix = [0.0]
        for value in values + values:
            prefix.append(prefix[-1] + value)
        prefixes[name] = prefix
    rng, schedule_hash = random.Random(config["seed"]), hashlib.sha256()
    deltas = {arm: [] for arm in ARMS[1:]}
    excesses = {arm: [] for arm in ARMS}
    for _ in range(config["resamples"]):
        selected = blocks(rng, count, length)
        schedule_hash.update((canonical(selected) + "\n").encode("utf-8"))
        sampled = {}
        for name, prefix in prefixes.items():
            value = math.fsum(prefix[start + take] - prefix[start] for start, take in selected)
            # Never discard explosive draws and retain only well-behaved/favorable bootstrap results.
            if not math.isfinite(value) or abs(value) > math.log(1e12):
                result["status"] = "NUMERICAL_RANGE_UNSUPPORTED"
                return result
            sampled[name] = math.expm1(value) * 100
        for arm in ARMS[1:]:
            deltas[arm].append(sampled[arm] - sampled[ARMS[0]])
        for arm in ARMS:
            excesses[arm].append(sampled[arm] - sampled["INDUSTRY_BASKET"])
        result["completed_resamples"] += 1
    tail = (1 - config["confidence_level"]) / 2
    for arm, values in deltas.items():
        result["comparisons"][arm]["conditional_percentile_interval_pp"] = [quantile(values, tail), quantile(values, 1 - tail)]
    for arm, values in excesses.items():
        result["arm_excess"][arm]["conditional_percentile_interval_pp"] = [quantile(values, tail), quantile(values, 1 - tail)]
    result.update(status="CONDITIONAL_PATH_DIAGNOSTIC_ONLY", draw_schedule_sha256=schedule_hash.hexdigest())
    return result
