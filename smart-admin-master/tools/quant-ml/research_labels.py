"""Research labels from frozen bar indices and explicit execution receipts. Never infer fills."""

from decimal import Decimal

from register_research_protocol import canonical, checksum, day, number, require, text
from research_kronos_contract import bar


def digest(value):
    return checksum(canonical(value).encode("utf-8"))


def delta(exit_price, entry_price):
    return float((Decimal(str(exit_price)) / Decimal(str(entry_price)) - 1) * 100)


def sourced(document, field):
    require(isinstance(document, dict), "原始来源缺失")
    text(document.get("source_reference"), "原始来源引用")
    value = document.get(field)
    require(value is not None and document.get(field + "_sha256") == digest(value), "原始来源内容checksum不一致：" + field)
    return value


def first_boundary(bars, entry_price, target_pct, stop_pct, minimum_exit_bar):
    target = Decimal(str(entry_price)) * (1 + Decimal(str(target_pct)) / 100)
    stop = Decimal(str(entry_price)) * (1 - Decimal(str(stop_pct)) / 100)
    for position, row in enumerate(bars[1:], 1):
        if position < minimum_exit_bar:
            continue
        opened, high, low = (Decimal(str(row[key])) for key in ("open", "high", "low"))
        # Open is known to precede the rest of the bar; a gap can determine the first boundary.
        if opened >= target:
            return {"status": "TARGET_FIRST", "date": row["date"]}
        if opened <= stop:
            return {"status": "STOP_FIRST", "date": row["date"]}
        if high >= target and low <= stop:
            return {"status": "AMBIGUOUS_INTRABAR", "date": row["date"]}
        if high >= target:
            return {"status": "TARGET_FIRST", "date": row["date"]}
        if low <= stop:
            return {"status": "STOP_FIRST", "date": row["date"]}
    return {"status": "NOT_TRIGGERED", "date": None}


def build(observation, market, execution, config, execution_rules_sha256, benchmark=None):
    """Produce forward-return labels separately from actual receipt-based trade payoffs."""
    require(isinstance(config, dict) and config.get("execution_policy") == "RECEIPT_REQUIRED", "禁止从日K推断成交")
    event, horizon = config.get("event"), config.get("horizon")
    require(event in ("DIRECTION_POSITIVE", "INDUSTRY_EXCESS_POSITIVE", "TARGET_BEFORE_STOP")
            and type(horizon) is int and horizon in (5, 10, 20), "事件/周期无效")
    require(type(config.get("minimum_exit_bar")) is int and 2 <= config["minimum_exit_bar"] <= horizon,
            "股票研究至少从进入后的下一根持有日K允许退出")
    for key in ("target_pct", "stop_pct"):
        number(config.get(key), key, strictly_positive=True)
    require(config["stop_pct"] < 100, "止损幅度须小于100%")
    for key in ("round_trip_cost_pct", "slippage_pct"):
        number(config.get(key), key)
    require(config.get("slippage_treatment") in ("ADDITIONAL_ASSUMED_SLIPPAGE", "ALREADY_IN_RECEIPT_PRICES"),
            "需明确成交价格是否已含滑点")
    require(config.get("direction_basis") == "NET_FORWARD_RETURN"
            and config.get("excess_basis") == "NET_STOCK_MINUS_GROSS_BENCHMARK", "需冻结方向/超额收益定义")
    observed = observation["observation_date"]
    label_date = observation["label_dates"][str(horizon)]
    day(observed)
    result = {"security_id": observation["security_id"], "observation_date": observed,
              "partition": observation["partition"], "event": event, "horizon": horizon,
              "label_date": label_date, "status": "UNAVAILABLE", "outcome": None,
              "forward_gross_return_pct": None, "forward_net_return_pct": None,
              "actual_trade_gross_return_pct": None, "actual_trade_net_return_pct": None,
              "payoff_scenario": None, "payoff_status": "UNAVAILABLE", "barrier": None,
              "source_digests": {"config": digest(config), "execution_rules": execution_rules_sha256},
              "research_only": True, "formal_allowed": False}
    if market is None:
        result["status"] = "MARKET_SOURCE_MISSING"
        return result
    require(market.get("security_id") == observation["security_id"], "行情来源标的不一致")
    require(market.get("adjust_type") == "forward" and market.get("point_in_time_adjustment_audited") is True,
            "复权及观察日输入未审核")
    require(market.get("completed_daily_bars") is True, "行情源未确认已完成日K，不能使用盘中未收盘数据")
    bars = sourced(market, "bars")
    require(isinstance(bars, list) and len(bars) == 21, "行情源须完整包含冻结21根实际日K")
    for row, expected in zip(bars, observation["bar_dates"]):
        bar(row, expected)
    require([row["date"] for row in bars] == observation["bar_dates"], "行情日期与冻结索引不一致")
    require(day(market.get("data_cutoff")) >= day(bars[-1]["date"]), "行情源标签尚未成熟")
    result["source_digests"]["market"] = market["bars_sha256"]
    if execution is None:
        result["status"] = "EXECUTION_SOURCE_MISSING"
        return result
    receipt = sourced(execution, "receipt")
    require(isinstance(receipt, dict) and receipt.get("security_id") == observation["security_id"]
            and receipt.get("observation_date") == observed, "成交来源未绑定观察身份")
    require(receipt.get("rules_sha256") == execution_rules_sha256, "成交来源未绑定同一执行规则")
    require(receipt.get("basis") in ("ACTUAL_RECEIPT", "AUDITED_SIMULATION_RECEIPT"), "成交依据类型未知")
    require(receipt.get("slippage_treatment") == config["slippage_treatment"], "成交滑点口径与冻结规则不一致")
    require(receipt["basis"] != "ACTUAL_RECEIPT" or receipt["slippage_treatment"] == "ALREADY_IN_RECEIPT_PRICES",
            "实际成交价已体现执行偏差，不能再次按假设滑点扣减")
    result["execution_basis"] = receipt["basis"]
    result["source_digests"]["execution"] = execution["receipt_sha256"]
    if receipt.get("status") == "UNFILLED":
        text(receipt.get("unfilled_reason"), "未成交原因")
        require(receipt.get("entry_price") is None and receipt.get("exit_price") is None, "未成交不能附带成交收益价格")
        result.update(status="UNFILLED", payoff_status="CASH_IDENTITY", payoff_scenario="UNFILLED",
                      actual_trade_gross_return_pct=0, actual_trade_net_return_pct=0)
        return result
    if receipt.get("status") != "FILLED":
        result["status"] = "EXECUTION_UNCONFIRMED"
        return result
    require(receipt.get("entry_date") == observation["entry_date"] and receipt.get("entry_allowed") is True,
            "进入日期不符或无可成交确认")
    require(bars[1]["volume"] > 0, "进入日日K无成交量，不能确认成交")
    entry = receipt.get("entry_price")
    number(entry, "entry_price", strictly_positive=True)
    require(bars[1]["low"] <= entry <= bars[1]["high"], "进入价不在实际日K范围")
    gross = delta(bars[horizon]["close"], entry)
    costs = config["round_trip_cost_pct"] + (config["slippage_pct"] if config["slippage_treatment"] == "ADDITIONAL_ASSUMED_SLIPPAGE" else 0)
    result["slippage_treatment"] = config["slippage_treatment"]
    net = gross - costs
    result.update(forward_gross_return_pct=gross, forward_net_return_pct=net)
    boundary = first_boundary(bars[:horizon + 1], entry, config["target_pct"], config["stop_pct"], config["minimum_exit_bar"])
    result["barrier"] = boundary
    result["receipt_barrier_alignment"] = "NOT_ASSESSED"  # Receipt authenticity/strategy compliance needs source audit.
    if event == "TARGET_BEFORE_STOP":
        result["status"] = boundary["status"]
        if boundary["status"] in ("TARGET_FIRST", "STOP_FIRST"):
            result["outcome"] = int(boundary["status"] == "TARGET_FIRST")
    elif event == "DIRECTION_POSITIVE":
        result.update(status="AVAILABLE", outcome=int(net > 0))
    elif benchmark is None:
        result["status"] = "BENCHMARK_SOURCE_MISSING"
    else:
        require(day(benchmark.get("membership_known_date")) <= day(observed), "行业基准归属晚于观察日")
        levels = sourced(benchmark, "levels")
        require(isinstance(levels, dict), "行业基准结构错误")
        for value in (receipt["entry_date"], label_date):
            number(levels.get(value), "benchmark level", strictly_positive=True)
        result["source_digests"]["benchmark"] = benchmark["levels_sha256"]
        benchmark_return = delta(levels[label_date], levels[receipt["entry_date"]])
        result.update(status="AVAILABLE", benchmark_gross_return_pct=benchmark_return,
                      industry_excess_return_pct=net - benchmark_return, outcome=int(net > benchmark_return))
    # Forward close return is a label, not a fictitious realized exit. Only a receipt creates a trade payoff.
    if receipt.get("exit_date") is not None:
        dates = [row["date"] for row in bars[:horizon + 1]]
        require(receipt["exit_date"] in dates, "退出日期不在冻结观察周期")
        position = dates.index(receipt["exit_date"])
        require(position >= config["minimum_exit_bar"] and receipt.get("exit_allowed") is True, "同日退出或退出可成交证据不足")
        require(bars[position]["volume"] > 0, "退出日日K无成交量，不能确认成交")
        exit_price = receipt.get("exit_price")
        number(exit_price, "exit_price", strictly_positive=True)
        require(bars[position]["low"] <= exit_price <= bars[position]["high"], "退出价不在实际日K范围")
        require(receipt.get("exit_reason") in ("TARGET", "STOP", "TIME_LIMIT", "MANUAL"), "退出原因未知")
        payoff = delta(exit_price, entry)
        scenario = "UNRESOLVED" if receipt["exit_reason"] == "TIME_LIMIT" or payoff == 0 else "WIN" if payoff > 0 else "LOSS"
        result.update(payoff_status="AVAILABLE", payoff_scenario=scenario,
                      actual_trade_gross_return_pct=payoff, actual_trade_net_return_pct=payoff - costs)
    return result
