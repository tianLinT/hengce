"""Review declared pre-submit marks and limit-price stress. No fill inference or order mutation."""

from collections import defaultdict
from datetime import timedelta
from decimal import Decimal, ROUND_HALF_UP
from fractions import Fraction

from register_research_protocol import day, number, require
from research_labels import sourced
from research_source_audit import digest, timestamp


def validate_policy(policy):
    require(isinstance(policy, dict) and set(policy) == {"method", "lookback_sessions", "max_reference_participation_pct",
            "max_industry_weight_pct", "max_mark_age_seconds", "pending_order_policy"}
            and policy["method"] == "LIMIT_PRICE_STRESS_WITH_PRIOR_SESSION_VOLUME"
            and policy["pending_order_policy"] == "EXPLICIT_NONE_AT_SNAPSHOT", "买入时风控政策格式不支持")
    require(type(policy["lookback_sessions"]) is int and 5 <= policy["lookback_sessions"] <= 60, "容量参考窗口须为5～60个此前交易日")
    require(type(policy["max_mark_age_seconds"]) is int and 1 <= policy["max_mark_age_seconds"] <= 300, "买入时估值陈旧门槛须为1～300秒")
    for key in ("max_reference_participation_pct", "max_industry_weight_pct"):
        number(policy[key], key, strictly_positive=True)
        require(policy[key] <= 100, "买入时风控比例不得超过100%")
    return policy


def dec(value, positive=False):
    number(value, "买入时风险数值", strictly_positive=positive)
    return Decimal(str(value))


def money(value):
    require(value.is_finite() and abs(value) <= Decimal("1000000000000"), "买入时金额超出有界范围")
    return value.quantize(Decimal(".01"), rounding=ROUND_HALF_UP)


def assess(policy, ledger, snapshot, order, cash, holdings, prior_orders, used_quantity, calendar, dividend_net_assets=Decimal(0), dividend_tax_cash_reserve=Decimal(0), share_events=(), bonus_tax_liability=Decimal(0), bonus_tax_cash_reserve=Decimal(0)):
    require(isinstance(snapshot, dict) and snapshot.get("schema_version") == "hengce.quant.pretrade-snapshot.v1"
            and snapshot.get("order_id") == order["order_id"] and snapshot.get("price_basis") == "RAW_UNADJUSTED"
            and snapshot.get("currency") == "CNY" and snapshot.get("volume_unit") == "SHARES", "买入前快照身份/量价单位不完整")
    require(isinstance(snapshot.get("source_reference"), str) and snapshot["source_reference"].strip(), "买入前快照缺少来源引用")
    require(snapshot.get("pending_reservations") == [] and type(snapshot["pending_reservations"]) is list,
            "须明确无其他待成交预留；非空/未知预留暂不支持，不能猜测可用资金")
    as_of = timestamp(snapshot.get("as_of_utc"))
    submitted, executed = timestamp(order.get("submitted_at_utc")), timestamp(order.get("executed_at_utc"))
    require(as_of < submitted <= executed
            and all((value + timedelta(hours=8)).date() == day(order["date"]) for value in (as_of, submitted, executed)),
            "快照必须早于提交，提交不晚于成交，且属于同一上海业务日")
    for previous in prior_orders:
        if previous["date"] == order["date"]:
            require(timestamp(previous.get("executed_at_utc")) <= as_of, "当前资金/持仓不能使用快照之后的同日成交")
    require(order.get("decision_order_type") == "LIMIT", "当前只核对明确声明的限价订单，不能将市价单补成限价")
    limit = dec(order.get("decision_limit_price"), True)
    ids = set(holdings) | {order["security_id"]}
    marks = snapshot.get("marks")
    require(isinstance(marks, list) and len(marks) == len(ids), "须覆盖全部实际持仓及本次标的，不能遗漏持仓估值")
    by_id = {}
    for mark in marks:
        require(isinstance(mark, dict) and type(mark.get("security_id")) is int and mark["security_id"] in ids
                and mark["security_id"] not in by_id, "买入前估值标的重复/越界")
        price = dec(mark.get("price"), True)
        observed, known = timestamp(mark.get("price_observed_at_utc")), timestamp(mark.get("price_known_at_utc"))
        require(observed <= known <= as_of and 0 <= (as_of - observed).total_seconds() <= policy["max_mark_age_seconds"],
                "价格事件/接收在快照之后或已过期，不能以新接收时间掩盖旧价格")
        require(isinstance(mark.get("industry_id"), str) and 0 < len(mark["industry_id"].strip()) <= 160
                and mark["industry_id"].strip().upper() not in ("UNKNOWN", "UNCLASSIFIED", "N/A", "未知")
                and timestamp(mark.get("industry_known_at_utc")) <= as_of, "行业未知或归属在快照之后才可见")
        by_id[mark["security_id"]] = (price, mark["industry_id"])
    require(set(by_id) == ids, "买入前估值遗漏持仓")
    position = calendar.index(order["date"])
    lookback = policy["lookback_sessions"]
    require(position >= lookback, "缺少足够的此前冻结交易日")
    expected_dates = calendar[position - lookback:position]
    bars = snapshot.get("liquidity_bars")
    require(isinstance(bars, list) and [row.get("date") for row in bars if isinstance(row, dict)] == expected_dates
            and len(bars) == lookback, "容量必须使用完整此前交易日，不能用当日日K或挑选高成交量日期")
    unit_events = sorted((event for event in share_events if event["security_id"] == order["security_id"]
                          and expected_dates[0] < event["effective_date"] <= order["date"]),
                         key=lambda event: (event["effective_date"], event["event_id"]))
    for event in unit_events:
        require(timestamp(event["terms_known_at_utc"]) <= as_of, "容量股数单位不能使用快照之后才可见的拆并比例")
        require(timestamp(event["effective_date"] + "T01:00:00Z") <= as_of, "拆并日初切片尚未到，容量参考股数单位未确定")
    volumes, adjustments = [], []
    for row in bars:
        require(type(row.get("security_id")) is int and row["security_id"] == order["security_id"], "容量参考混用其他标的")
        known = timestamp(row.get("published_at_utc"))
        close = timestamp(row["date"] + "T07:00:00Z")
        require(close <= known <= as_of, "历史日成交量尚未完成或在快照之后才发布")
        volume = dec(row.get("volume"))
        require(volume == volume.to_integral_value() and volume <= Decimal("1e15"), "容量参考须为有界整数股数，不能混用手或异常小数")
        current_units, applied = Fraction(volume), []
        for event in unit_events:
            if row["date"] < event["effective_date"]:
                current_units *= Fraction(event["ratio_numerator"], event["ratio_denominator"])
                require(current_units <= 10 ** 18, "拆并单位换算后的容量参考超出有界范围")
                applied.append(event["event_id"])
        if applied:
            adjustments.append({"date": row["date"], "raw_volume_shares": float(volume), "event_ids": applied,
                                "current_unit_numerator": str(current_units.numerator), "current_unit_denominator": str(current_units.denominator)})
        volumes.append(current_units)
    reference_volume = sum(volumes) / lookback
    quantity = order["quantity"]
    notional = money(limit * quantity)
    require(notional > 0, "限价预留金额不足一分")
    fees = sum((money(max(notional * Decimal(str(rule["rate_pct"])) / 100, Decimal(str(rule["minimum_cny"]))))
                for rule in ledger["fee_components"] if rule["side"] in ("BUY", "BOTH")), Decimal(0))
    slippage = money(notional * Decimal(str(ledger["additional_buy_slippage_pct"])) / 100)
    debit = notional + fees + slippage
    after_cash = cash - debit
    after_holdings = dict(holdings)
    after_holdings[order["security_id"]] = after_holdings.get(order["security_id"], 0) + quantity
    values = {identity: money(by_id[identity][0] * count) for identity, count in after_holdings.items()}
    nav = money(after_cash + sum(values.values(), Decimal(0)) + dividend_net_assets - bonus_tax_liability)
    industry_values = defaultdict(Decimal)
    for identity, value in values.items():
        industry_values[by_id[identity][1]] += value
    breaches = []
    if after_cash < 0:
        breaches.append("INSUFFICIENT_LIMIT_PRICE_RESERVED_CASH")
    if dividend_tax_cash_reserve > 0 and after_cash - dividend_tax_cash_reserve < 0:
        breaches.append("INSUFFICIENT_CASH_AFTER_DIVIDEND_TAX_RESERVE")
    if bonus_tax_cash_reserve > 0 and after_cash - dividend_tax_cash_reserve - bonus_tax_cash_reserve < 0:
        breaches.append("INSUFFICIENT_CASH_AFTER_BONUS_TAX_RESERVE")
    if nav <= 0:
        breaches.append("NONPOSITIVE_LIMIT_PRICE_STRESS_NAV")
    if len(after_holdings) > ledger["max_positions"]:
        breaches.append("POSITION_COUNT_LIMIT")
    weights = {str(identity): float(value / nav * 100) for identity, value in values.items()} if nav > 0 else None
    industry_weights = {identity: float(value / nav * 100) for identity, value in industry_values.items()} if nav > 0 else None
    gross = float(sum(values.values(), Decimal(0)) / nav * 100) if nav > 0 else None
    if nav > 0:
        if any(value / nav * 100 > Decimal(str(ledger["max_position_weight_pct"])) for value in values.values()):
            breaches.append("SINGLE_POSITION_WEIGHT_LIMIT")
        if sum(values.values(), Decimal(0)) / nav * 100 > Decimal(str(ledger["max_gross_weight_pct"])):
            breaches.append("GROSS_WEIGHT_LIMIT")
        if any(value / nav * 100 > Decimal(str(policy["max_industry_weight_pct"])) for value in industry_values.values()):
            breaches.append("INDUSTRY_WEIGHT_LIMIT")
    account_quantity = used_quantity + quantity
    participation = float(Fraction(account_quantity) / reference_volume * 100) if reference_volume > 0 else None
    if reference_volume == 0:
        breaches.append("ZERO_PRIOR_SESSION_REFERENCE_VOLUME")
    elif Fraction(account_quantity) > reference_volume * Fraction(Decimal(str(policy["max_reference_participation_pct"]))) / 100:
        breaches.append("PRIOR_SESSION_VOLUME_REFERENCE_LIMIT")
    # Receipt consistency is a retrospective check; fill price is never used to construct decision-time features.
    if Decimal(str(order["price"])) > limit:
        breaches.append("RECEIPT_FILL_ABOVE_DECLARED_LIMIT")
    return {"status": "BREACHES_FOUND" if breaches else "CHECKED_DECLARATIONS_ONLY", "breaches": breaches,
            "assessment_basis": "DECLARED_LIMIT_PRICE_STRESS_AT_PRE_SUBMIT_MARKS", "cash_before_cny": float(cash),
            "dividend_net_receivable_cny": float(dividend_net_assets),
            "dividend_tax_cash_reserve_cny": float(dividend_tax_cash_reserve),
            "bonus_tax_liability_cny": float(bonus_tax_liability), "bonus_tax_cash_reserve_cny": float(bonus_tax_cash_reserve),
            "reserved_debit_cny": float(debit), "stress_cash_after_cny": float(after_cash), "stress_nav_cny": float(nav),
            "position_weights_pct": weights, "industry_weights_pct": industry_weights, "gross_weight_pct": gross,
            "position_count": len(after_holdings), "reference_volume_shares": float(reference_volume),
            "reference_volume_adjustments": adjustments,
            "gross_account_quantity_including_order": account_quantity, "reference_participation_pct": participation}


def audit(evidence, source, report):
    policy = evidence["execution"].get("portfolio_pretrade")
    if policy is not None:
        validate_policy(policy)
    account_complete = report["status"] in ("COMPLETE_DESCRIPTIVE_ONLY", "VALUATION_INCOMPLETE", "DIVIDEND_TAX_UNRESOLVED", "DIVIDEND_TAX_HISTORY_INCOMPLETE",
                                            "BONUS_NET_ASSETS_UNRESOLVED", "BONUS_VALUATION_HISTORY_INCOMPLETE",
                                            "BONUS_TAX_UNRESOLVED", "BONUS_TAX_HISTORY_INCOMPLETE")
    buys = [row for row in source["orders"] if isinstance(row, dict) and row.get("side") == "BUY"]
    result = {"schema_version": "hengce.quant.pretrade-risk-review.v1", "status": "NOT_CONFIGURED", "orders": [],
              "policy_sha256": digest(policy) if policy is not None else None, "expected_buy_orders": len(buys) if account_complete else None,
              "checked_buy_orders": 0, "breached_buy_orders": 0, "gap_buy_orders": 0,
              "research_only": True, "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False,
              "source_authenticity": "DECLARATIONS_ONLY", "execution_capacity_proven": False,
              "limitations": ["PRIOR_SESSION_VOLUME_IS_A_REFERENCE_NOT_LIVE_DEPTH", "NO_FILL_OR_MARKET_IMPACT_PROOF",
                              "PENDING_RESERVATIONS_MUST_BE_EXPLICITLY_EMPTY", "SNAPSHOT_SOURCES_AND_TIMES_NOT_AUTHENTICATED"]}
    if policy is None:
        return result
    if not account_complete:
        result["status"] = "ACCOUNT_INCOMPLETE"
        return result
    snapshots = {}
    if "pretrade_snapshots" in source or "pretrade_snapshots_sha256" in source:
        rows = sourced(source, "pretrade_snapshots")
        require(isinstance(rows, list) and len(rows) <= 20000, "买入前快照数量/格式无效")
        expected = {order["order_id"] for order in buys}
        for row in rows:
            require(isinstance(row, dict) and isinstance(row.get("order_id"), str) and row["order_id"] in expected
                    and row["order_id"] not in snapshots, "买入前快照重复或错绑非本组买入订单")
            snapshots[row["order_id"]] = row
    cash = Decimal(str(evidence["execution"]["portfolio_ledger"]["initial_cash_cny"]))
    holdings, used, prior = {}, defaultdict(int), []
    movements = report.get("cash_flow_settlements", []) + report.get("dividend_book", {}).get("cash_settlements", [])
    movements += report.get("dividend_book", {}).get("tax_debit_settlements", [])
    movements += report.get("bonus_share_book", {}).get("tax_debit_settlements", [])
    movements += report.get("bonus_share_book", {}).get("tax_refund_settlements", [])
    flows = iter(sorted(movements, key=lambda row: (row["date"], row["posted_at_utc"])))
    next_flow = next(flows, None)
    conversions = iter(sorted(report.get("share_action_book", {}).get("conversions", []), key=lambda row: (row["date"], row["credited_at_utc"])))
    next_conversion = next(conversions, None)
    credits = iter(report.get("bonus_share_book", {}).get("credits", []))
    next_credit = next(credits, None)
    require(len(source["orders"]) == len(report["transactions"]), "风险核对与账本订单不完整")
    for order, transaction in zip(source["orders"], report["transactions"]):
        require(order["order_id"] == transaction["order_id"], "风险核对与账本订单顺序不一致")
        while next_conversion is not None and next_conversion["date"] <= order["date"]:
            security = next_conversion["security_id"]
            require(holdings.get(security, 0) == next_conversion["total_before_quantity"], "风险持仓重放与拆并前实际股数不一致")
            holdings[security] = next_conversion["total_after_quantity"]
            next_conversion = next(conversions, None)
        while next_credit is not None and next_credit["date"] <= order["date"]:
            security = next_credit["security_id"]
            holdings[security] = holdings.get(security, 0) + next_credit["total_credited_quantity"]
            next_credit = next(credits, None)
        while next_flow is not None and (next_flow["date"] < order["date"]
                or next_flow["date"] == order["date"] and next_flow.get("phase") == "PREOPEN"):
            cash += Decimal(str(next_flow["signed_amount_cny"]))
            next_flow = next(flows, None)
        identity, quantity = order["security_id"], order["quantity"]
        if order["side"] == "BUY":
            snapshot = snapshots.get(order["order_id"])
            if snapshot is None:
                row = {"status": "INPUT_GAPS", "reason": "PRETRADE_SNAPSHOT_MISSING"}
            else:
                try:
                    require(transaction.get("bonus_net_assets_known_before", True) is True,
                            "送转权益尚未到账估值或税额未知，不能猜测买入时净资产")
                    require(transaction.get("bonus_tax_refund_receivable_before_cny", 0) == 0,
                            "退税应收尚未到账，本批不推算盘中应收估值或将其当作现金")
                    holdings_known = transaction.get("holdings_state_known_at_utc")
                    if holdings_known is not None:
                        require(timestamp(holdings_known) <= timestamp(snapshot.get("as_of_utc")), "买入前快照不能使用未来到账的拆并股数")
                    cash_known = transaction.get("cash_state_known_at_utc")
                    if cash_known is not None:
                        require(timestamp(cash_known) <= timestamp(snapshot.get("as_of_utc")), "买入前快照不能使用未来盘前税款收退后的资金状态")
                    dividend_net = transaction.get("dividend_net_receivable_before_cny", 0)
                    require(dividend_net is not None, "分红税额未知，不能猜测买入时净资产")
                    balance_known = transaction.get("dividend_balance_known_at_utc")
                    if balance_known is not None:
                        require(timestamp(balance_known) <= timestamp(snapshot.get("as_of_utc")), "买入前快照尚不能使用未来确认的分红应收")
                    reserve = transaction.get("dividend_tax_cash_reserve_before_cny", 0)
                    require(reserve is not None, "分红税额未知，不能猜测可用现金预留")
                    bonus_liability = transaction.get("bonus_tax_liability_before_cny", 0)
                    bonus_reserve = transaction.get("bonus_tax_cash_reserve_before_cny", 0)
                    require(bonus_liability is not None and bonus_reserve is not None, "送转最终税额未知，不能猜测净资产或可用现金预留")
                    bonus_known = transaction.get("bonus_tax_balance_known_at_utc")
                    if bonus_known is not None:
                        require(timestamp(bonus_known) <= timestamp(snapshot.get("as_of_utc")), "买入前快照不能使用未来送转税评估或扣款资料")
                    row = assess(policy, evidence["execution"]["portfolio_ledger"], snapshot, order, cash, holdings,
                                 prior, used[(order["date"], identity)], evidence["calendar"]["sessions"], Decimal(str(dividend_net)), Decimal(str(reserve)),
                                 report.get("share_action_book", {}).get("events", []) + report.get("bonus_share_book", {}).get("unit_events", []),
                                 Decimal(str(bonus_liability)), Decimal(str(bonus_reserve)))
                except (ValueError, TypeError, KeyError, OverflowError) as error:
                    row = {"status": "INPUT_GAPS", "reason": "PRETRADE_INPUT_INVALID", "detail": str(error)}
            result["orders"].append(dict(row, order_id=order["order_id"], date=order["date"], security_id=identity))
        after = holdings.get(identity, 0) + (quantity if order["side"] == "BUY" else -quantity)
        if after:
            holdings[identity] = after
        else:
            holdings.pop(identity, None)
        used[(order["date"], identity)] += quantity
        cash = Decimal(str(transaction["cash_after_cny"]))
        prior.append(order)
    result["checked_buy_orders"] = sum(row["status"] == "CHECKED_DECLARATIONS_ONLY" for row in result["orders"])
    result["breached_buy_orders"] = sum(row["status"] == "BREACHES_FOUND" for row in result["orders"])
    result["gap_buy_orders"] = sum(row["status"] == "INPUT_GAPS" for row in result["orders"])
    result["status"] = ("INPUT_GAPS" if result["gap_buy_orders"] else "BREACHES_FOUND" if result["breached_buy_orders"]
                        else "CHECKED_DECLARATIONS_ONLY" if buys else "NO_BUY_ORDERS")
    return result
