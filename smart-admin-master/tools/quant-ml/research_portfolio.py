"""Bounded raw-price cash/share accounting. Receipts only; no matching or adoption."""

import math
from collections import Counter, defaultdict
from decimal import Decimal, ROUND_HALF_UP

from register_research_protocol import canonical, checksum, day, number, require, text
from research_comparison import ARMS
from research_kronos_contract import bar
from research_labels import sourced
import research_industry_benchmark
import research_industry_attribution
import research_source_audit
import research_pretrade_risk
import research_cash_flows
import research_dividends
import research_deferred_dividend_tax as deferred_tax
import research_share_reorganizations as share_actions
import research_bonus_entitlements as bonus_actions
import research_bonus_tax as bonus_tax
import research_bonus_tax_revisions as bonus_revisions
import research_corporate_timeline as corporate_timeline
import research_corporate_registration as corporate_registration
import research_mixed_corporate as mixed_corporate
from research_source_audit import timestamp


def digest(value):
    return checksum(canonical(value).encode("utf-8"))


def dec(value, name, positive=False):
    number(value, name, strictly_positive=positive)
    return Decimal(str(value))


def money(value):
    require(value.is_finite() and abs(value) <= Decimal("1000000000000"), "单项金额超过本批一万亿元的有界范围")
    return value.quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)


def pct(value, denominator):
    result = float(value / denominator * 100)
    require(math.isfinite(result), "组合指标超出有限数值范围")
    return result


def output_money(value):
    require(abs(value) <= Decimal("1000000000000"), "账本金额超过本批一万亿元的有界范围")
    result = float(value)
    require(math.isfinite(result), "金额超出有限数值范围")
    return result


def validate_config(config, spec):
    require(isinstance(config, dict) and config.get("currency") == "CNY"
            and config.get("price_basis") == "RAW_UNADJUSTED", "组合须冻结未复权人民币口径")
    policies = {"initial_positions": "EMPTY",
                "execution_policy": "EXPLICIT_COMPLETED_ORDER_RECEIPTS", "quantity_policy": "INTEGER_SHARES",
                "settlement_policy": "SALE_CASH_AVAILABLE_IN_RECORDED_ORDER", "valuation_policy": "RAW_CLOSE_CENT_PER_SECURITY",
                "turnover_policy": "GROSS_BUY_PLUS_SELL_OVER_PRIOR_NAV", "limit_check_basis": "CLOSE_MARK_ONLY_DESCRIPTIVE",
                "tail_policy": "WORST_CEIL_ALPHA_DAILY_RETURNS"}
    require(all(config.get(key) == value for key, value in policies.items()), "组合账本政策缺失或不受支持")
    require(config.get("cash_flow_policy") in ("NONE", research_cash_flows.POLICY), "外部资金核算政策不受支持")
    require(config.get("corporate_action_policy") in ("REJECT_ACTION_WINDOWS", research_dividends.POLICY, deferred_tax.POLICY,
            share_actions.POLICY, bonus_actions.POLICY, bonus_actions.VALUED_POLICY, bonus_tax.POLICY, bonus_revisions.POLICY,
            mixed_corporate.POLICY), "公司行为核算政策不受支持")
    cash = dec(config.get("initial_cash_cny"), "初始现金", True)
    require(cash == money(cash), "初始现金须精确到分")
    require(config.get("slippage_treatment") in ("ADDITIONAL_ASSUMED_SLIPPAGE", "ALREADY_IN_RECEIPT_PRICES"), "滑点口径未冻结")
    buy_slip = dec(config.get("additional_buy_slippage_pct"), "买入额外滑点")
    sell_slip = dec(config.get("additional_sell_slippage_pct"), "卖出额外滑点")
    require(buy_slip + sell_slip == (Decimal(str(spec["slippage_pct"])) if config["slippage_treatment"] == "ADDITIONAL_ASSUMED_SLIPPAGE" else 0),
            "额外滑点与协议不一致或重复扣减实际成交偏差")
    components = config.get("fee_components")
    require(isinstance(components, list) and bool(components), "逐项费用规则缺失")
    names, round_trip_rate = set(), Decimal(0)
    for component in components:
        require(isinstance(component, dict), "费用组件格式错误")
        text(component.get("name"), "费用名称")
        require(component["name"] not in names and component.get("side") in ("BUY", "SELL", "BOTH"), "费用名称重复或方向无效")
        names.add(component["name"])
        rate = dec(component.get("rate_pct"), "费用比例")
        minimum = dec(component.get("minimum_cny"), "单订单单项最低费用")
        require(minimum == money(minimum), "最低费用须精确到分")
        round_trip_rate += rate * (2 if component["side"] == "BOTH" else 1)
    require(round_trip_rate == Decimal(str(spec["round_trip_cost_pct"])), "逐项双边基础费率与协议不一致")
    for name in ("max_position_weight_pct", "max_gross_weight_pct"):
        require(0 < dec(config.get(name), name) <= 100, "仓位阈值须为0～100%")
    require(type(config.get("max_positions")) is int and 1 <= config["max_positions"] <= 100, "持仓数阈值无效")
    require(type(config.get("min_risk_return_days")) is int and 20 <= config["min_risk_return_days"] <= 1000, "风险收益日期门槛须至少20日")
    require(type(config.get("min_tail_observations")) is int and config["min_tail_observations"] >= 5, "尾部至少需5个观测")
    require(0 < dec(config.get("tail_alpha"), "尾部比例", True) <= Decimal("0.1"), "尾部比例须不高于10%")


def risk(daily, initial_cash, config):
    if any(row.get("performance_nav_cny", row["nav_cny"]) is None for row in daily):
        return {"status": "VALUATION_INCOMPLETE", "total_return_pct": None, "max_drawdown_pct": None,
                "historical_var_loss_pct": None, "historical_es_loss_pct": None, "daily_return_days": None}
    navs = [Decimal(str(row.get("performance_nav_cny", row["nav_cny"]))) for row in daily]
    returns, peak, maximum = [], initial_cash, Decimal(0)
    prior = initial_cash
    for nav in navs:
        maximum = max(maximum, (peak - nav) / peak)
        peak = max(peak, nav)
        returns.append(pct(nav - prior, prior))
        prior = nav
    # First session is the frozen observation/start session, before any possible entry.
    returns = returns[1:]
    count = math.ceil(float(config["tail_alpha"]) * len(returns))
    supported = len(returns) >= config["min_risk_return_days"] and count >= config["min_tail_observations"]
    worst = sorted(returns)[:count]
    return {"status": "DESCRIPTIVE_ONLY", "total_return_pct": pct(navs[-1] - initial_cash, initial_cash),
            "return_basis": "END_SESSION_FLOW_NEUTRAL_UNITIZED" if config["cash_flow_policy"] == research_cash_flows.POLICY else "NO_EXTERNAL_FLOWS",
            "max_drawdown_pct": float(maximum * 100), "daily_return_days": len(returns),
            "tail_status": "DESCRIPTIVE_ONLY" if supported else "INSUFFICIENT_TAIL_SUPPORT", "tail_observations": count,
            "historical_var_loss_pct": -worst[-1] if supported else None,
            "historical_es_loss_pct": -sum(worst) / len(worst) if supported else None}


def build(config, source, observations, sessions, market, corporate, spec, arm, parameter_hash, calendar, corporate_checks=None):
    validate_config(config, spec)
    require(source.get("schema_version") == "hengce.quant.portfolio-source.v1" and source.get("arm_id") == arm
            and source.get("protocol_sha256") == digest(spec) and source.get("parameters_sha256") == parameter_hash
            and source.get("execution_rules_sha256") == spec["evidence"]["execution"]["sha256"], "组合来源未绑定协议/方案/冻结参数")
    require(source.get("basis") in ("ACTUAL_RECEIPT", "AUDITED_SIMULATION_RECEIPT")
            and source.get("slippage_treatment") == config["slippage_treatment"], "成交来源/滑点依据不一致")
    require(source["basis"] != "ACTUAL_RECEIPT" or config["slippage_treatment"] == "ALREADY_IN_RECEIPT_PRICES", "实际成交价不能再扣假设滑点")
    require(type(source.get("execution_complete")) is bool, "须明确是否拥有完整成交记录")
    orders, decisions, flows = (sourced(source, key) for key in ("orders", "opportunities", "cash_flows"))
    require(isinstance(orders, list) and len(orders) <= 20000 and isinstance(decisions, list) and isinstance(flows, list), "组合来源格式/数量无效")
    expected = {(row["security_id"], row["observation_date"]): row for row in observations}
    decision_map = {}
    for row in decisions:
        require(isinstance(row, dict) and type(row.get("security_id")) is int, "机会来源标的格式无效")
        key = (row.get("security_id"), row.get("observation_date"))
        require(key in expected and key not in decision_map and row.get("status") in ("FILLED", "UNFILLED", "NOT_SELECTED", "UNKNOWN"), "机会清单重复/越界/状态无效")
        if row["status"] != "FILLED":
            text(row.get("reason"), "未成交/未入选/未知原因")
        decision_map[key] = row["status"]
    require(set(decision_map) == set(expected), "不得遗漏冻结机会或只保留成交赢家")
    counts = Counter(decision_map.values())
    initial = Decimal(str(config["initial_cash_cny"]))
    result = {"arm_id": arm, "status": "INCOMPLETE", "daily": [], "transactions": [], "risk": None,
              "opportunities": {name: counts[name] for name in ("FILLED", "UNFILLED", "NOT_SELECTED", "UNKNOWN")},
              "opportunity_count": len(expected), "filled_opportunity_coverage": counts["FILLED"] / len(expected),
              "research_only": True, "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False,
              "source_authenticity": "DECLARATIONS_ONLY"}
    failures = []
    if not source["execution_complete"] or counts["UNKNOWN"]:
        failures.append("EXECUTION_INCOMPLETE")
    if flows and config["cash_flow_policy"] == "NONE":
        failures.append("EXTERNAL_CASH_FLOWS_UNSUPPORTED")
    if config["cash_flow_policy"] == research_cash_flows.POLICY and source.get("cash_flows_complete") is not True:
        failures.append("EXTERNAL_CASH_FLOW_SOURCE_INCOMPLETE")
    security_ids = sorted({row["security_id"] for row in observations})
    coverage, actions = sourced(corporate, "coverage"), sourced(corporate, "events")
    require(isinstance(coverage, dict) and isinstance(actions, list), "公司行为来源格式无效")
    require(isinstance(coverage.get("security_ids"), list) and all(type(identity) is int for identity in coverage["security_ids"])
            and coverage["security_ids"] == security_ids and coverage.get("start_date") == sessions[0]
            and coverage.get("end_date") == sessions[-1], "公司行为审计未覆盖完整共同标的/区间")
    if coverage.get("complete") is not True:
        failures.append("CORPORATE_ACTION_SOURCE_INCOMPLETE")
    mixed = config["corporate_action_policy"] == mixed_corporate.POLICY
    if mixed:
        try:
            mixed_corporate.guard(corporate_checks, corporate)
        except (ValueError, TypeError, KeyError) as error:
            failures.append("MIXED_CORPORATE_PREREQUISITES_NOT_MET")
            result["mixed_prerequisite_detail"] = str(error)
    revised_bonus = mixed or config["corporate_action_policy"] == bonus_revisions.POLICY
    deferred_bonus = mixed or config["corporate_action_policy"] in (bonus_tax.POLICY, bonus_revisions.POLICY)
    bonus_enabled = mixed or config["corporate_action_policy"] in (bonus_actions.POLICY, bonus_actions.VALUED_POLICY, bonus_tax.POLICY, bonus_revisions.POLICY)
    valued_bonus = mixed or config["corporate_action_policy"] in (bonus_actions.VALUED_POLICY, bonus_tax.POLICY, bonus_revisions.POLICY)
    dividend_enabled = mixed or config["corporate_action_policy"] in (research_dividends.POLICY, deferred_tax.POLICY)
    allowed_actions = (("CASH_DIVIDEND",) + bonus_actions.TYPES if mixed else bonus_actions.TYPES if bonus_enabled
                       else share_actions.TYPES if config["corporate_action_policy"] == share_actions.POLICY else ("CASH_DIVIDEND",))
    if actions and (config["corporate_action_policy"] == "REJECT_ACTION_WINDOWS"
                    or any(not isinstance(event, dict) or event.get("type") not in allowed_actions for event in actions)):
        failures.append("CORPORATE_ACTION_WINDOW_UNSUPPORTED")
    if dividend_enabled and source.get("dividend_records_complete") is not True:
        failures.append("DIVIDEND_RECORDS_INCOMPLETE")
    if (mixed or config["corporate_action_policy"] == deferred_tax.POLICY) and source.get("dividend_tax_debits_complete") is not True:
        failures.append("DIVIDEND_TAX_DEBIT_RECORDS_INCOMPLETE")
    if config["corporate_action_policy"] == share_actions.POLICY and source.get("share_action_records_complete") is not True:
        failures.append("SHARE_ACTION_RECORDS_INCOMPLETE")
    if bonus_enabled and source.get("bonus_records_complete") is not True:
        failures.append("BONUS_RECORDS_INCOMPLETE")
    if valued_bonus and source.get("bonus_valuation_records_complete") is not True:
        failures.append("BONUS_VALUATION_RECORDS_INCOMPLETE")
    if deferred_bonus and source.get("bonus_tax_debits_complete") is not True:
        failures.append("BONUS_TAX_DEBIT_RECORDS_INCOMPLETE")
    if revised_bonus and (source.get("bonus_tax_revisions_complete") is not True or source.get("bonus_tax_refunds_complete") is not True):
        failures.append("BONUS_TAX_REVISION_OR_REFUND_RECORDS_INCOMPLETE")
    if failures:
        result["blocking_reasons"] = failures
        return result
    flows_by_date = research_cash_flows.prepare(flows, sessions, orders) if config["cash_flow_policy"] == research_cash_flows.POLICY else {}
    deferred = mixed or config["corporate_action_policy"] == deferred_tax.POLICY
    dividend_actions = [event for event in actions if event["type"] == "CASH_DIVIDEND"] if mixed else actions
    bonus_events = [event for event in actions if event["type"] in bonus_actions.TYPES] if mixed else actions
    dividends = (research_dividends.DividendBook(dividend_actions, source, sessions, calendar, security_ids, deferred=deferred)
                 if dividend_enabled else None)
    shares = (share_actions.ShareReorganizationBook(actions, source, sessions, calendar, security_ids)
              if config["corporate_action_policy"] == share_actions.POLICY else None)
    bonus = (bonus_actions.BonusEntitlementBook(bonus_events, source, sessions, calendar, security_ids,
                                               [order.get("order_id") for order in orders], valued=valued_bonus, deferred=deferred_bonus, revised=revised_bonus)
             if bonus_enabled else None)
    require(market.get("price_basis") == "RAW_UNADJUSTED" and market.get("currency") == "CNY"
            and market.get("volume_unit") == "SHARES" and market.get("amount_unit") == "CNY"
            and market.get("completed_daily_bars") is True, "账本不能使用前复权价格、未知量额单位或未收盘行情")
    rows = sourced(market, "rows")
    require(isinstance(rows, list) and len(rows) <= 100000, "估值行情格式/数量无效")
    prices = {}
    for row in rows:
        require(isinstance(row, dict) and type(row.get("security_id")) is int, "行情标的格式无效")
        key = (row.get("security_id"), row.get("date"))
        require(key[0] in security_ids and key[1] in sessions and key not in prices, "估值行情重复或越界")
        bar(row)
        prices[key] = row
    require(day(market.get("data_cutoff")) >= day(sessions[-1]), "估值来源截止不足")
    by_date, identities, previous_key = defaultdict(list), set(), None
    for order in orders:
        require(isinstance(order, dict) and type(order.get("security_id")) is int, "订单标的格式无效")
        text(order.get("order_id"), "完整成交订单ID")
        require(order["order_id"] not in identities and type(order.get("sequence")) is int and order["sequence"] > 0, "订单重复或缺少实际顺序")
        identities.add(order["order_id"])
        key = (order.get("date"), order["sequence"])
        require(key[0] in sessions and (previous_key is None or key > previous_key), "订单必须按实际日期/顺序严格递增")
        previous_key = key
        opportunity = (order.get("security_id"), order.get("observation_date"))
        require(opportunity in expected and decision_map[opportunity] == "FILLED", "订单不属于已成交冻结机会")
        require(order.get("side") in ("BUY", "SELL") and order.get("execution_allowed") is True
                and order.get("complete_order") is True, "须提供完整聚合订单及可成交依据")
        require(type(order.get("quantity")) is int and order["quantity"] > 0, "成交股数须为正整数")
        dec(order.get("price"), "成交价", True)
        quote = prices.get((opportunity[0], order["date"]))
        require(quote is not None and quote["volume"] > 0 and quote["amount"] > 0
                and quote["low"] <= order["price"] <= quote["high"], "成交日缺行情/零量额或价格超出实际范围")
        if order["side"] == "BUY":
            require(order["date"] == expected[opportunity]["entry_date"], "买入必须是冻结观察后的下一根进入日")
        require(expected[opportunity]["entry_date"] <= order["date"] <= expected[opportunity]["label_dates"]["20"], "订单越过冻结机会区间")
        by_date[order["date"]].append(order)
    require({(row["security_id"], row["observation_date"]) for row in orders if row["side"] == "BUY"}
            == {key for key, status in decision_map.items() if status == "FILLED"}, "已成交机会缺少真实买入订单")
    cash, lots, total_fees, total_slippage, total_notional = initial, {}, Decimal(0), Decimal(0), Decimal(0)
    breaches, missing_marks, prior_nav = [], [], initial
    performance_nav, flow_settlements, net_external_flow = initial, [], Decimal(0)
    for value in sessions:
        traded, used_volume = Decimal(0), defaultdict(int)
        cash_state_known_at = None
        holdings_state_known_at = shares.open_session(value, lots, by_date[value]) if shares else None
        if bonus is not None:
            holdings_state_known_at = bonus.open_session(value, lots, by_date[value])
        if deferred_bonus and not mixed:
            morning = bonus.deferred_tax.scheduled(value, "PREOPEN")
            require(len({row[0] for row in morning}) == len(morning), "盘前送转税事项同秒无实际先后证据")
            for clock, kind, _, movement in sorted(morning):
                cash = bonus.deferred_tax.process(kind, movement, cash, clock)
                if kind in ("BONUS_TAX_DEBIT", "BONUS_TAX_REFUND"):
                    cash_state_known_at = max(cash_state_known_at or movement["known_at_utc"], movement["known_at_utc"])
        if dividends is not None:
            dividends.open_session(value, by_date[value])
        if mixed:
            morning = bonus.deferred_tax.scheduled(value, "PREOPEN") + dividends.deferred.scheduled(value, "PREOPEN")
            for clock, kind, _, movement in mixed_corporate.ordered(morning, source):
                tax_book = bonus.deferred_tax if kind.startswith("BONUS_") else dividends.deferred
                cash = tax_book.process(kind, movement, cash, clock)
                known = mixed_corporate.known_at(kind, movement, clock, source)
                if kind in ("TAX_DEBIT", "BONUS_TAX_DEBIT", "BONUS_TAX_REFUND"):
                    cash_state_known_at = max(cash_state_known_at or known, known)
        if deferred and not mixed:
            morning = dividends.deferred.scheduled(value, "PREOPEN")
            require(len({row[0] for row in morning}) == len(morning), "盘前税资料/扣款同秒无实际先后证据，本批不猜测")
            for clock, kind, _, movement in sorted(morning):
                cash = dividends.deferred.process(kind, movement, cash, clock)
                if kind == "TAX_DEBIT":
                    cash_state_known_at = clock
        if deferred:
            for order in by_date[value]:
                executed = timestamp(order.get("executed_at_utc"))
                require(timestamp(value + "T01:00:00Z") <= executed <= timestamp(value + "T07:00:00Z"),
                        "递延税窗口须有日初切片之后、收盘之前的完整订单执行时间")
        for order in by_date[value]:
            side, identity, quantity = order["side"], order["security_id"], order["quantity"]
            notional = money(Decimal(str(order["price"])) * quantity)
            require(notional > 0, "成交金额不足一分，不能按零成本获得股数")
            fee_rules = [component for component in config["fee_components"] if component["side"] in (side, "BOTH")]
            fees = order.get("fees_cny")
            require(isinstance(fees, dict) and set(fees) == {row["name"] for row in fee_rules}, "订单逐项费用缺失或多算")
            total_fee = Decimal(0)
            for component in fee_rules:
                expected_fee = money(max(notional * Decimal(str(component["rate_pct"])) / 100, Decimal(str(component["minimum_cny"]))))
                require(dec(fees[component["name"]], "回执费用") == expected_fee, "回执费用与冻结单订单费率/最低收费不一致")
                total_fee += expected_fee
            slip = money(notional * Decimal(str(config["additional_buy_slippage_pct" if side == "BUY" else "additional_sell_slippage_pct"])) / 100)
            require(dec(order.get("additional_slippage_cny"), "额外滑点费用") == slip, "滑点成本错算或重复扣减")
            used_volume[identity] += quantity
            require(used_volume[identity] <= prices[(identity, value)]["volume"], "本账户成交量超过当日实际成交量")
            if side == "BUY":
                require(cash >= notional + total_fee + slip, "现金不足；不能借用后续卖出资金或隐含杠杆")
                cash -= notional + total_fee + slip
                lots[order["order_id"]] = {"security_id": identity, "observation_date": order["observation_date"], "date": value, "remaining": quantity}
            else:
                allocations = order.get("allocations")
                require(isinstance(allocations, list) and bool(allocations), "卖出须明确对应原买入批次，不能猜测FIFO")
                sold, seen = 0, set()
                for allocation in allocations:
                    lot_id, amount = allocation.get("buy_order_id"), allocation.get("quantity")
                    lot = lots.get(lot_id)
                    require(lot_id not in seen and lot is not None and type(amount) is int and amount > 0, "卖出分配重复/未知或数量无效")
                    seen.add(lot_id)
                    require(lot["security_id"] == identity and lot["observation_date"] == order["observation_date"]
                            and lot["date"] < value and lot.get("sellable_from", value) <= value and lot["remaining"] >= amount,
                            "禁止同日卖出、超卖、未到可卖日期或跨机会挪用股数")
                    lot["remaining"] -= amount
                    sold += amount
                require(sold == quantity, "卖出分配与回执数量不一致")
                cash += notional - total_fee - slip
                require(cash >= 0, "卖出费用导致负现金")
            traded += notional
            total_notional += notional
            total_fees += total_fee
            total_slippage += slip
            dividend_gross, dividend_tax = dividends.balances() if dividends is not None else (Decimal(0), Decimal(0))
            dividend_cash_reserve = dividends.cash_reserve() if dividends else Decimal(0)
            result["transactions"].append({"order_id": order["order_id"], "date": value, "side": side, "quantity": quantity,
                                           "notional_cny": output_money(notional), "fees_cny": output_money(total_fee),
                                           "dividend_net_receivable_before_cny": output_money(dividend_gross - dividend_tax) if dividend_tax is not None else None,
                                           "dividend_balance_known_at_utc": dividends.balance_known_at() if dividends else None,
                                           "dividend_tax_cash_reserve_before_cny": output_money(dividend_cash_reserve) if dividend_cash_reserve is not None else None,
                                           "cash_state_known_at_utc": cash_state_known_at,
                                           "holdings_state_known_at_utc": holdings_state_known_at,
                                           "bonus_net_assets_known_before": not bonus or not bonus.pending and not bonus.unknown_tax,
                                           "additional_slippage_cny": output_money(slip), "cash_after_cny": output_money(cash)})
            if deferred_bonus:
                tax_liability = bonus.deferred_tax.liability()
                result["transactions"][-1].update(bonus_tax_liability_before_cny=output_money(tax_liability) if tax_liability is not None else None,
                    bonus_tax_cash_reserve_before_cny=output_money(tax_liability) if tax_liability is not None else None,
                    bonus_tax_balance_known_at_utc=bonus.deferred_tax.known_at())
            if revised_bonus:
                result["transactions"][-1]["bonus_tax_refund_receivable_before_cny"] = output_money(bonus.deferred_tax.refund_receivable())
        if dividends is not None:
            dividends.record_close(value, lots)
        if shares is not None:
            shares.record_close(value, lots)
        if bonus is not None:
            bonus.record_close(value, lots)
        bonus_state = bonus.snapshot(value) if bonus is not None else None
        bonus_gap = bonus_state is not None and not bonus_state["net_assets_known"]
        holdings = defaultdict(int)
        for lot in lots.values():
            holdings[lot["security_id"]] += lot["remaining"]
        holdings = {identity: quantity for identity, quantity in holdings.items() if quantity}
        entitlement_values = {}
        if valued_bonus:
            for claim in bonus_state["pending_entitlements"]:
                identity = claim["security_id"]
                prior = entitlement_values.get(identity, Decimal(0))
                entitlement_values[identity] = (None if claim["valuation_cny"] is None or prior is None
                                                else prior + Decimal(str(claim["valuation_cny"])))
        entitlement_value = (Decimal(str(bonus_state["gross_entitlement_value_cny"]))
                             if bonus_state and bonus_state["gross_entitlement_value_cny"] is not None else Decimal(0))
        positions, missing = [], []
        for identity in sorted(set(holdings) | set(entitlement_values)):
            quantity = holdings.get(identity, 0)
            tradable = sum(lot["remaining"] for lot in lots.values() if lot["security_id"] == identity
                           and lot["date"] < value and lot.get("sellable_from", value) <= value)
            quote = prices.get((identity, value))
            if quote is None and quantity:
                missing.append(identity)
                positions.append({"security_id": identity, "quantity": quantity, "tradable_quantity": tradable, "market_value_cny": None})
                continue
            positions.append({"security_id": identity, "quantity": quantity,
                              "tradable_quantity": tradable,
                              "market_value_cny": output_money(money(Decimal(str(quote["close"])) * quantity)) if quantity else 0})
        if valued_bonus:
            for position in positions:
                rights = entitlement_values.get(position["security_id"], Decimal(0))
                position["bonus_entitlement_value_cny"] = output_money(rights) if rights is not None else None
                position["risk_exposure_value_cny"] = (None if rights is None or position["market_value_cny"] is None
                                                       else output_money(Decimal(str(position["market_value_cny"])) + rights))
        equity_value = None if missing else sum((Decimal(str(row["market_value_cny"])) for row in positions), Decimal(0))
        dividend_gross, dividend_tax = dividends.balances() if dividends is not None else (Decimal(0), Decimal(0))
        bonus_liability = bonus.deferred_tax.liability() if deferred_bonus else Decimal(0)
        bonus_refund_value = bonus.deferred_tax.refund_receivable() if revised_bonus else Decimal(0)
        before_flow_nav = (None if missing or dividend_tax is None or bonus_gap or bonus_liability is None
                           else cash + equity_value + entitlement_value + bonus_refund_value + dividend_gross - dividend_tax - bonus_liability)
        if before_flow_nav is not None:
            require(before_flow_nav > 0, "组合净值非正，不能继续计算收益")
        payments = dividends.close_receipts(value) if dividends is not None else []
        external = flows_by_date.get(value, [])
        require(not ({row["posted_at_utc"] for row in payments} & {row["posted_at_utc"] for row in external}),
                "红利与外部资金同秒且无跨类型实际顺序，本批不猜测先后")
        movements = [(row["posted_at_utc"], "DIVIDEND", row["event_id"], row) for row in payments]
        movements += [(row["posted_at_utc"], "EXTERNAL", row["sequence"], row) for row in external]
        if deferred:
            tax_events = dividends.deferred.scheduled(value, "AFTER_CLOSE")
            for clock, _, _, _ in tax_events:
                require(sum(item[0] == clock for item in movements + tax_events) == 1, "收盘后税事件与其他记录同秒无先后证据，本批不猜测")
            movements += tax_events
        if deferred_bonus:
            tax_events = bonus.deferred_tax.scheduled(value, "AFTER_CLOSE")
            for clock, _, _, _ in tax_events:
                require(sum(item[0] == clock for item in movements + tax_events) == 1, "收盘后送转税与其他事项同秒无实际先后证据")
            revision_clocks = [clock for clock, kind, _, _ in tax_events if kind == "BONUS_TAX_REVISION"]
            if revision_clocks and external:
                require(min(row["posted_at_utc"] for row in external) > max(revision_clocks),
                        "本批要求同日全部税务修订早于外部资金，不猜入金后修订的单位收益归属")
            movements += tax_events
        session_flow = Decimal(0)
        ordered_movements = mixed_corporate.ordered(movements, source) if mixed else sorted(movements, key=lambda item: item[:3])
        for clock, kind, _, movement in ordered_movements:
            if valued_bonus and kind == "EXTERNAL" and bonus_state["value_known_at_utc"] is not None:
                require(timestamp(clock) > timestamp(bonus_state["value_known_at_utc"]),
                        "外部资金不能在权益估值可见之前或同秒使用该净资产；本批不猜跨类型顺序")
            if kind == "DIVIDEND":
                cash = dividends.pay(movement, cash)
            elif kind in ("TAX_ASSESSMENT", "TAX_DEBIT"):
                cash = dividends.deferred.process(kind, movement, cash, clock)
            elif kind in ("BONUS_TAX_ASSESSMENT", "BONUS_TAX_DEBIT", "BONUS_TAX_REVISION", "BONUS_TAX_REFUND"):
                cash = bonus.deferred_tax.process(kind, movement, cash, clock)
                if kind == "BONUS_TAX_REVISION" and before_flow_nav is not None:
                    before_flow_nav += Decimal(str(movement["previous_final_tax_cny"])) - Decimal(str(movement["revised_final_tax_cny"]))
                    require(before_flow_nav > 0, "税务修订后净值非正，不能借后续入金恢复为同一绩效窗口")
            else:
                gross, tax = dividends.balances() if dividends is not None else (Decimal(0), Decimal(0))
                if deferred_bonus:
                    tax_known_at = bonus.deferred_tax.known_at()
                    require(tax_known_at is None or timestamp(tax_known_at) < timestamp(clock), "外部资金不能使用尚不可见或同秒无顺序的送转扣税资料")
                bonus_liability = bonus.deferred_tax.liability() if deferred_bonus else Decimal(0)
                bonus_refund_value = bonus.deferred_tax.refund_receivable() if revised_bonus else Decimal(0)
                noncash_value = (None if equity_value is None or tax is None or bonus_gap or bonus_liability is None
                                 else equity_value + entitlement_value + bonus_refund_value + gross - tax - bonus_liability)
                cash, posted_flow, settled = research_cash_flows.settle([movement], cash, noncash_value)
                session_flow += posted_flow
                flow_settlements.extend(settled)
        net_external_flow += session_flow
        dividend_gross, dividend_tax = dividends.balances() if dividends is not None else (Decimal(0), Decimal(0))
        if deferred_bonus:
            bonus_state.update(unknown_tax_event_ids=sorted(bonus.unknown_tax),
                net_assets_known=bonus_state["gross_entitlement_value_cny"] is not None and not bonus.unknown_tax)
            bonus_gap = not bonus_state["net_assets_known"]
            bonus_liability = bonus.deferred_tax.liability()
        bonus_refund_value = bonus.deferred_tax.refund_receivable() if revised_bonus else Decimal(0)
        gross_unknown = missing or (bonus_gap and (not deferred_bonus or bonus_state["gross_entitlement_value_cny"] is None))
        gross_assets = None if gross_unknown else cash + equity_value + entitlement_value + bonus_refund_value + dividend_gross
        nav = None if gross_assets is None or dividend_tax is None or bonus_liability is None else gross_assets - dividend_tax - bonus_liability
        if nav is not None and before_flow_nav is not None:
            require(nav == before_flow_nav + session_flow, "内部红利到账不得变成额外本金或重复增加净值")
        if nav is not None:
            require(nav > 0, "出金后净值不得清零；本批不支持清算后重新开户")
        if before_flow_nav is None or prior_nav is None or performance_nav is None or deferred_bonus and bonus.deferred_tax.history:
            performance_nav = None
        else:
            performance_nav = performance_nav * before_flow_nav / prior_nav
        for identity in missing:
            missing_marks.append({"date": value, "security_id": identity})
        row = {"date": value, "cash_cny": output_money(cash), "positions": positions,
               "missing_valuation_securities": missing, "nav_cny": output_money(nav) if nav is not None else None,
               "nav_before_external_flow_cny": output_money(before_flow_nav) if before_flow_nav is not None else None,
               "external_flow_cny": output_money(session_flow),
               "performance_nav_cny": output_money(performance_nav) if performance_nav is not None else None,
               "dividend_gross_receivable_cny": output_money(dividend_gross),
               "dividend_tax_liability_cny": output_money(dividend_tax) if dividend_tax is not None else None,
               "unresolved_dividend_tax_events": sorted(dividends.unknown_tax) if dividends else [],
               "assets_before_dividend_tax_liability_cny": output_money(gross_assets) if gross_assets is not None else None,
               "gross_turnover_pct": pct(traded, prior_nav) if prior_nav is not None else None}
        if bonus_state is not None:
            row["bonus_entitlements"] = bonus_state
        if deferred_bonus:
            row.update(bonus_tax_liability_cny=output_money(bonus_liability) if bonus_liability is not None else None,
                       bonus_tax_paid_cny=output_money(sum((account["paid"] + account.get("refunded", Decimal(0)) for account in bonus.deferred_tax.accounts.values()), Decimal(0))),
                       bonus_tax_cash_reserve_cny=output_money(bonus_liability) if bonus_liability is not None else None,
                       gross_assets_before_all_tax_cny=output_money(gross_assets) if gross_assets is not None else None)
            row["assets_before_dividend_tax_liability_cny"] = output_money(gross_assets - bonus_liability) if gross_assets is not None and bonus_liability is not None else None
        if revised_bonus:
            row.update(bonus_tax_refund_receivable_cny=output_money(bonus_refund_value),
                bonus_tax_net_paid_cny=output_money(sum((account["paid"] for account in bonus.deferred_tax.accounts.values()), Decimal(0))),
                bonus_tax_refunded_cny=output_money(sum((account["refunded"] for account in bonus.deferred_tax.accounts.values()), Decimal(0))))
        if nav is not None:
            gross = equity_value + entitlement_value
            row["gross_weight_pct"] = pct(gross, nav)
            for position in positions:
                weight = pct(Decimal(str(position.get("risk_exposure_value_cny", position["market_value_cny"]))), nav)
                position["weight_pct"] = weight
                if weight > config["max_position_weight_pct"]:
                    breaches.append({"date": value, "type": "CLOSE_SINGLE_POSITION_WEIGHT", "security_id": position["security_id"], "value": weight})
            if row["gross_weight_pct"] > config["max_gross_weight_pct"] or len(positions) > config["max_positions"]:
                breaches.append({"date": value, "type": "CLOSE_GROSS_WEIGHT_OR_POSITION_COUNT", "value": row["gross_weight_pct"]})
        else:
            row["gross_weight_pct"] = None
        result["daily"].append(row)
        prior_nav = nav
    tax_unknown = dividends is not None and bool(dividends.unknown_tax)
    tax_history_gap = deferred and bool(dividends.deferred.history)
    result.update(status="VALUATION_INCOMPLETE" if missing_marks else "DIVIDEND_TAX_UNRESOLVED" if tax_unknown else "DIVIDEND_TAX_HISTORY_INCOMPLETE" if tax_history_gap else "COMPLETE_DESCRIPTIVE_ONLY",
                  missing_valuations=missing_marks, limit_breaches=breaches,
                  fees_cny=output_money(total_fees), additional_slippage_cny=output_money(total_slippage),
                  traded_notional_cny=output_money(total_notional), total_gross_turnover_over_initial_cash_pct=pct(total_notional, initial),
                  risk=risk(result["daily"], initial, config), market_coverage=len(prices) / (len(sessions) * len(security_ids)),
                  cash_flow_settlements=flow_settlements, net_external_flow_cny=output_money(net_external_flow),
                  ending_lots=[dict(buy_order_id=key, **value) for key, value in lots.items() if value["remaining"]])
    if dividends is not None:
        gross, tax = dividends.balances()
        result["dividend_book"] = {"accruals": dividends.accruals, "cash_settlements": dividends.settlements,
                                   "ending_gross_receivable_cny": output_money(gross), "ending_tax_liability_cny": output_money(tax) if tax is not None else None,
                                   "unresolved_tax": dividends.unknown_tax, "research_only": True, "formal_allowed": False,
                                   "buy_allowed": False, "eligible_for_adoption": False}
        if tax_unknown:
            result["blocking_reasons"] = ["DIVIDEND_TAX_UNRESOLVED"]
            result["risk"]["status"] = "DIVIDEND_TAX_UNRESOLVED"
        elif tax_history_gap:
            result["blocking_reasons"] = ["DIVIDEND_TAX_HISTORICAL_NET_NAV_UNKNOWN"]
            result["risk"]["status"] = "DIVIDEND_TAX_HISTORY_INCOMPLETE"
        if deferred:
            result["dividend_book"].update(tax_assessment_journal=dividends.deferred.journal,
                tax_debit_settlements=dividends.deferred.settlements, tax_gap_history=dividends.deferred.history,
                current_tax_resolved=not tax_unknown)
    if shares is not None:
        result["share_action_book"] = {"events": list(shares.events.values()), "conversions": shares.journal, "research_only": True, "formal_allowed": False,
                                       "buy_allowed": False, "eligible_for_adoption": False,
                                       "note": "仅有来源的逐批次整数拆并；股数变化不是收入，不推算碎股、现金替代或送转税额。"}
    if bonus is not None:
        if bonus.valuations is not None:
            bonus.valuations.finish()
        result["bonus_share_book"] = {"events": list(bonus.events.values()), "unit_events": bonus.unit_events(),
                                      "accruals": bonus.accruals, "credits": bonus.credits, "valuation_gap_history": bonus.history,
                                      "ending_pending_entitlements": bonus_state["pending_entitlements"],
                                      "unknown_tax_events": bonus.unknown_tax, "research_only": True,
                                      "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False}
        if bonus.valuations is not None:
            result["bonus_share_book"]["entitlement_marks"] = bonus.valuations.journal
        if bonus.history:
            result["status"] = "BONUS_NET_ASSETS_UNRESOLVED" if bonus_gap else "BONUS_VALUATION_HISTORY_INCOMPLETE"
            result["blocking_reasons"] = ["BONUS_ENTITLEMENT_OR_TAX_VALUATION_UNKNOWN"]
            result["risk"]["status"] = result["status"]
        if deferred_bonus:
            tax_book = bonus.deferred_tax
            tax_book.finish()
            result["bonus_share_book"].update(tax_assessment_journal=tax_book.journal, tax_debit_settlements=tax_book.settlements,
                tax_gap_history=tax_book.history, current_tax_resolved=not tax_book.current_unknown)
            if revised_bonus:
                result["bonus_share_book"].update(tax_revision_journal=tax_book.revision_journal, tax_refund_settlements=tax_book.refund_settlements,
                    ending_tax_refund_receivable_cny=output_money(tax_book.refund_receivable()))
            if tax_book.current_unknown or tax_book.history:
                result["status"] = "BONUS_TAX_UNRESOLVED" if tax_book.current_unknown else "BONUS_TAX_HISTORY_INCOMPLETE"
                result["blocking_reasons"] = ["BONUS_TAX_POINT_IN_TIME_GAP"]
                result["risk"]["status"] = result["status"]
    if mixed:
        result["mixed_corporate_book"] = {"policy": mixed_corporate.POLICY, "registered_lots_checked": True,
            "cash_and_tax_replayed": True, "source_authenticity": "DECLARATIONS_ONLY", "research_only": True,
            "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False,
            "note": "仅本政策支持范围内的回执账务重放；来源/成交真实性和整体效果未认证，不代表可正式交易。"}
    return result


def generate(spec, evidence, payload):
    require(payload.get("scope_name") is None, "子窗口必须由冻结的多窗口验证入口执行")
    return _generate(spec, evidence, payload)


def generate_scoped(spec, evidence, payload, scope):
    frozen = evidence["execution"].get("portfolio_validation", {}).get("scopes", [])
    require(scope in frozen and payload.get("scope_name") == scope.get("name") and payload.get("partition") == scope.get("partition"),
            "窗口未预注册或来源窗口身份不一致")
    observations = [row for row in evidence["observations"]["rows"] if row["partition"] == scope["partition"]
                    and scope["start_date"] <= row["observation_date"] <= scope["end_date"] and row["security_id"] in scope["security_ids"]]
    require(observations and min(row["observation_date"] for row in observations) == scope["start_date"]
            and max(row["observation_date"] for row in observations) == scope["end_date"]
            and max(row["label_dates"]["20"] for row in observations) == scope["label_end"]
            and sorted({row["security_id"] for row in observations}) == scope["security_ids"], "冻结窗口观察/标签/标的范围与清单不一致")
    require(isinstance(payload.get("arms"), dict) and all(isinstance(source, dict) and source.get("scope_sha256") == digest(scope)
                                                       for source in payload["arms"].values()), "四组来源未绑定同一冻结窗口")
    return _generate(spec, evidence, payload, observations)


def _generate(spec, evidence, payload, selected_observations=None):
    config = evidence["execution"].get("portfolio_ledger")
    validate_config(config, spec)
    partition = payload.get("partition")
    require(partition in spec["partitions"], "组合分区无效")
    observations = selected_observations if selected_observations is not None else [row for row in evidence["observations"]["rows"] if row["partition"] == partition]
    require(bool(observations), "冻结分区缺少观察")
    start, end = min(row["observation_date"] for row in observations), max(row["label_dates"]["20"] for row in observations)
    sessions = [value for value in evidence["calendar"]["sessions"] if start <= value <= end]
    require(2 <= len(sessions) <= 1000 and len({row["security_id"] for row in observations}) <= 100, "组合区间/标的超出有界范围")
    sources = payload.get("arms")
    require(isinstance(sources, dict) and set(sources) == set(ARMS) and all(isinstance(value, dict) for value in sources.values()), "必须保留A/B/C/D全部组合来源")
    require(len({source.get("basis") for source in sources.values()}) == 1, "实际成交与模拟组合不能混比")
    if config["cash_flow_policy"] == research_cash_flows.POLICY:
        research_cash_flows.common_schedule(sources)
    timeline = corporate_timeline.audit(evidence, payload, sessions, evidence["calendar"]["sessions"], sorted({row["security_id"] for row in observations}))
    registration = corporate_registration.audit(spec, evidence, payload, sessions, evidence["calendar"]["sessions"], observations, timeline)
    results = {arm: build(config, sources[arm], observations, sessions, payload.get("market", {}), payload.get("corporate_actions", {}),
                          spec, arm, digest(evidence["variants"]["arms"][arm]["parameters"]), evidence["calendar"]["sessions"],
                          {"timeline": timeline.get("arms", {}).get(arm, {}).get("status"),
                           "registration": registration.get("arms", {}).get(arm, {}).get("status")}) for arm in ARMS}
    if config["corporate_action_policy"] == mixed_corporate.POLICY:
        for arm, result in results.items():
            if "ending_lots" in result:
                mixed_corporate.reconcile_ending_lots(result["ending_lots"], registration["arms"][arm])
    for audit_result, checked, reason, label in (
            (timeline, "DECLARED_CONTRACTS_CHECKED_ONLY", "CORPORATE_TIMELINE_GAPS", "timeline"),
            (registration, "REGISTERED_LOTS_RECONCILED_ONLY", "REGISTRATION_REPLAY_GAPS", "registration")):
        if audit_result["status"] == "NOT_CONFIGURED":
            continue
        for arm, result in results.items():
            if audit_result.get("arms", {}).get(arm, {}).get("status") != checked:
                result.setdefault("blocking_reasons", []).append(reason)
                if result["status"] == "COMPLETE_DESCRIPTIVE_ONLY":
                    result["accounting_risk_before_" + label] = result["risk"]
                    result["risk"] = {key: None for key in result["risk"]}
                    result["risk"]["status"] = reason
                    result["status"] = reason
    for arm in ARMS:
        results[arm]["pretrade_review"] = research_pretrade_risk.audit(evidence, sources[arm], results[arm])
    comparisons = {}
    for arm in ARMS[1:]:
        base, candidate = results[ARMS[0]], results[arm]
        complete = base["status"] == candidate["status"] == "COMPLETE_DESCRIPTIVE_ONLY"
        comparisons[arm] = {"status": "DESCRIPTIVE_ONLY" if complete else "INCOMPLETE",
                            "net_return_delta_pp": candidate["risk"]["total_return_pct"] - base["risk"]["total_return_pct"] if complete else None,
                            "drawdown_worsening_pp": candidate["risk"]["max_drawdown_pct"] - base["risk"]["max_drawdown_pct"] if complete else None,
                            "gross_turnover_delta_pp": candidate["total_gross_turnover_over_initial_cash_pct"] - base["total_gross_turnover_over_initial_cash_pct"] if complete else None}
        tail_supported = complete and all(row["risk"]["historical_es_loss_pct"] is not None for row in (base, candidate))
        comparisons[arm].update(tail_loss_worsening_pp=candidate["risk"]["historical_es_loss_pct"] - base["risk"]["historical_es_loss_pct"] if tail_supported else None,
                                tail_status="DESCRIPTIVE_ONLY" if tail_supported else "INSUFFICIENT_OR_INCOMPLETE",
                                filled_coverage_delta_pp=(candidate["filled_opportunity_coverage"] - base["filled_opportunity_coverage"]) * 100 if complete else None)
    benchmark = research_industry_benchmark.attach(spec, evidence, payload, sessions, results, comparisons)
    attribution = research_industry_attribution.attach(evidence, payload, sessions, sorted({row["security_id"] for row in observations}), results, comparisons, benchmark)
    source_audit = research_source_audit.audit(spec, evidence, payload, sessions)
    return {"schema_version": "hengce.quant.portfolio-accounting-diagnostic.v1", "protocol_sha256": digest(spec),
            "config_sha256": digest(config), "initial_cash_cny": config["initial_cash_cny"], "partition": partition, "sessions": sessions,
            "arms": results, "comparisons": comparisons, "industry_benchmark": benchmark, "source_audit": source_audit, "corporate_action_timeline": timeline,
            "corporate_action_registration": registration,
            "industry_attribution": attribution,
            "research_only": True, "formal_allowed": False, "buy_allowed": False,
            "eligible_for_adoption": False, "missing_evidence": ["行业基准与完整滚动/独立标的配对统计", "真实来源/特征/可成交规则及容量认证",
                                                                "拆并混合/同方案多种送转与碎股现金替代及盘中税/首评低于实缴等例外、盘中/外币资金与清算重开", "买入时风控/行业集中度真实来源与正式准入"],
            "note": "原始价格、股数、现金及显式红利应收账本，仅依据完整订单与事件。不模拟撮合，不补缺失估值，不合成强制清仓；日末阈值只记违规，不能事后删交易改善净值。"}
