"""Replay declared share receipts to reconcile common registration lots; never cash or P&L."""

from collections import defaultdict
from copy import deepcopy

from register_research_protocol import require
from research_labels import digest, sourced
import research_corporate_timeline as timeline


KEY = "portfolio_corporate_registration"
SUPPORTED = {"CASH_DIVIDEND", "BONUS_SHARES", "CAPITALIZATION_SHARES"}


def validate_policy(policy):
    require(isinstance(policy, dict) and set(policy) == {"schema_version", "mode", "initial_positions", "group_scope", "max_orders", "max_lots"}
            and policy["schema_version"] == "hengce.quant.corporate-registration-policy.v1"
            and policy["mode"] == "REPLAY_DECLARED_SHARE_RECEIPTS_ONLY"
            and policy["initial_positions"] == "EMPTY"
            and policy["group_scope"] == "CASH_DIVIDEND_AND_INTEGER_BONUS", "共同登记回放政策格式/范围不支持")
    for key in ("max_orders", "max_lots"):
        require(type(policy[key]) is int and 1 <= policy[key] <= 20000, "共同登记订单/批次预算须为1～20000整数")


def bounded_groups(events, plans):
    require(all(event["type"] in SUPPORTED for event in events.values()), "共同登记回放首批不支持拆并/其他股数变换，不能静默忽略")
    intervals = defaultdict(list)
    for plan in plans.values():
        end = max(events[row["event_id"]].get("credit_date", plan["ex_date"]) for row in plan["components"])
        intervals[plan["security_id"]].append((plan["record_date"], end))
    for rows in intervals.values():
        rows.sort()
        require(all(left[1] < right[0] for left, right in zip(rows, rows[1:])),
                "同证券方案登记/到账区间重叠，不能推断未到账权益再分配或同日顺序")


def replay(spec, evidence, source, arm, observations, sessions, events, plans, policy):
    require(source.get("execution_complete") is True and source.get("schema_version") == "hengce.quant.portfolio-source.v1"
            and source.get("arm_id") == arm and source.get("protocol_sha256") == digest(spec)
            and source.get("parameters_sha256") == digest(evidence["variants"]["arms"][arm]["parameters"])
            and source.get("execution_rules_sha256") == spec["evidence"]["execution"]["sha256"], "共同登记须使用完整且绑定本协议/组别的成交来源")
    require(source.get("basis") in ("ACTUAL_RECEIPT", "AUDITED_SIMULATION_RECEIPT"), "共同登记成交来源口径未知")
    orders, opportunities = sourced(source, "orders"), sourced(source, "opportunities")
    require(isinstance(orders, list) and len(orders) <= policy["max_orders"] and isinstance(opportunities, list)
            and len(opportunities) == len(observations), "共同登记订单预算超限或机会清单不完整")
    expected = {(row["security_id"], row["observation_date"]): row for row in observations}
    decisions = {}
    for row in opportunities:
        require(isinstance(row, dict) and type(row.get("security_id")) is int, "共同登记机会身份错误")
        key = (row["security_id"], row.get("observation_date"))
        require(key in expected and key not in decisions and row.get("status") in ("FILLED", "UNFILLED", "NOT_SELECTED"),
                "共同登记机会遗漏/重复/未知，不能只回放赢家")
        decisions[key] = row["status"]
    require(set(decisions) == set(expected), "共同登记不能遗漏冻结机会")
    by_date, order_ids, buys = defaultdict(list), set(), set()
    for order in orders:
        # Timestamp, positive integer quantity, ID uniqueness and actual sequence were
        # checked by the prerequisite timeline. Bind orders to the frozen opportunity too.
        key = (order["security_id"], order.get("observation_date"))
        require(key in expected and decisions[key] == "FILLED" and order.get("execution_allowed") is True
                and order.get("complete_order") is True, "共同登记订单不属于完整可成交的冻结机会")
        require(expected[key]["entry_date"] <= order["date"] <= expected[key]["label_dates"]["20"], "共同登记订单越过冻结机会区间")
        if order["side"] == "BUY":
            require(order["date"] == expected[key]["entry_date"], "共同登记买入须属于冻结进入日")
            buys.add(key)
        by_date[order["date"]].append(order)
        order_ids.add(order["order_id"])
    require(buys == {key for key, value in decisions.items() if value == "FILLED"}, "共同登记已成交机会缺原始买入回执")
    declared = {row["group_id"]: row for row in sourced(source, "corporate_action_entitlements")}
    receipts = {row["event_id"]: row for row in sourced(source, "bonus_share_receipts")} if any(event["type"] != "CASH_DIVIDEND" for event in events.values()) else {}
    lots, records, claims, credits = {}, {}, {}, []
    total_remaining = defaultdict(int)

    def capacity():
        require(len(lots) <= policy["max_lots"] and all(0 <= value <= 10 ** 15 for value in total_remaining.values()),
                "共同登记批次/证券股数超过冻结预算，不截断或合并原批次")

    for date in sessions:
        due = [event for event in events.values() if event.get("credit_date") == date and event["event_id"] in claims]
        for event in sorted(due, key=lambda event: (receipts[event["event_id"]]["credited_at_utc"], event["event_id"])):
            identity = event["event_id"]
            originals = claims[identity]
            receipt = receipts[identity]
            allocations = {row["parent_lot_id"]: row for row in receipt["lot_allocations"]}
            require(set(allocations) == set(originals), "送转回执须覆盖实际登记全部批次，不能借同总数的其他批次")
            new_ids = []
            for parent, original in originals.items():
                allocation = allocations[parent]
                quantity = original["remaining"] * event["bonus_numerator"] // event["bonus_denominator"]
                require(allocation["eligible_quantity"] == original["remaining"] and allocation["bonus_quantity"] == quantity,
                        "送转逐批次分配须与真实登记余股一致，不能只核对合计")
                lot_id = "BONUS:" + identity + ":" + parent
                require(lot_id not in lots and lot_id not in order_ids, "送转派生批次与已有批次/订单身份冲突")
                require(receipt["tradable_from_date"] >= original.get("sellable_from", original["date"]), "不能通过送转提前解除原批次限制")
                lots[lot_id] = dict(original, remaining=quantity, parent_lot_id=parent, bonus_event_id=identity,
                                    credited_at_utc=receipt["credited_at_utc"], receipt_known_at_utc=receipt["receipt_known_at_utc"],
                                    sellable_from=receipt["tradable_from_date"])
                total_remaining[event["security_id"]] += quantity
                new_ids.append(lot_id)
                capacity()
            credits.append({"event_id": identity, "receipt_id": receipt["receipt_id"], "date": date,
                            "new_lot_ids": new_ids, "credited_quantity": sum(lots[key]["remaining"] for key in new_ids)})
            del claims[identity]
        for order in by_date[date]:
            identity, quantity = order["security_id"], order["quantity"]
            if order["side"] == "BUY":
                require(order["order_id"] not in lots, "买入ID不能覆盖已有批次")
                lots[order["order_id"]] = {"security_id": identity, "observation_date": order["observation_date"],
                                           "date": date, "remaining": quantity}
                total_remaining[identity] += quantity
            else:
                allocations = order.get("allocations")
                require(isinstance(allocations, list) and 0 < len(allocations) <= policy["max_lots"], "卖出须提供有界逐批分配，不猜测FIFO")
                seen, sold = set(), 0
                for allocation in allocations:
                    require(isinstance(allocation, dict) and set(allocation) == {"buy_order_id", "quantity"}, "卖出分配字段不完整")
                    lot_id, amount = allocation["buy_order_id"], allocation["quantity"]
                    require(isinstance(lot_id, str) and lot_id not in seen and lot_id in lots
                            and type(amount) is int and amount > 0, "卖出分配重复/未知批次或数量无效")
                    seen.add(lot_id)
                    lot = lots[lot_id]
                    require(lot["security_id"] == identity and lot["observation_date"] == order["observation_date"]
                            and lot["date"] < date and lot.get("sellable_from", date) <= date and lot["remaining"] >= amount,
                            "共同登记回放拒绝超卖/同日卖出/未到可卖日或跨证券机会挪用")
                    lot["remaining"] -= amount
                    sold += amount
                require(sold == quantity, "卖出分配合计与成交数量不一致")
                total_remaining[identity] -= quantity
            capacity()
        for group_id, plan in sorted(plans.items()):
            if plan["record_date"] != date:
                continue
            captured = {key: deepcopy(lot) for key, lot in sorted(lots.items()) if lot["security_id"] == plan["security_id"] and lot["remaining"] > 0}
            quantity = sum(lot["remaining"] for lot in captured.values())
            require(quantity == declared[group_id]["eligible_quantity"], "共同登记声明与收盘实际余股不一致，不能沿用买入原量或送转后股数")
            records[group_id] = {"group_id": group_id, "security_id": plan["security_id"], "record_date": date,
                                 "eligible_quantity": quantity, "lots": captured, "registered_lots_sha256": digest(captured)}
            for component in plan["components"]:
                event = events[component["event_id"]]
                if event["type"] == "CASH_DIVIDEND":
                    continue
                require(all(lot["remaining"] * event["bonus_numerator"] % event["bonus_denominator"] == 0 for lot in captured.values()),
                        "共同登记逐批次存在碎股，不能跨批次凑整或伪造现金替代")
                if captured:
                    claims[event["event_id"]] = deepcopy(captured)
    require(set(records) == set(plans), "共同登记回放未覆盖全部方案")
    remaining_claims = [{"event_id": identity, "registered_lots_sha256": digest(originals),
                         "eligible_quantity": sum(lot["remaining"] for lot in originals.values()),
                         "bonus_quantity": sum(lot["remaining"] * events[identity]["bonus_numerator"] // events[identity]["bonus_denominator"] for lot in originals.values())}
                        for identity, originals in sorted(claims.items())]
    return {"status": "REGISTERED_LOTS_RECONCILED_ONLY", "registered_lot_replay": True, "groups": records,
            "credits": credits, "pending_claims": remaining_claims, "closing_lots": lots,
            "closing_quantities": {str(key): value for key, value in sorted(total_remaining.items())},
            "orders_sha256": digest(orders), "source_sha256": digest(source), "cash_and_tax_replayed": False}


def audit(spec, evidence, payload, sessions, calendar, observations, timeline_report):
    policy = evidence["execution"].get(KEY)
    result = {"schema_version": "hengce.quant.corporate-registration-audit.v1", "status": "NOT_CONFIGURED", "arms": {},
              "policy_sha256": digest(policy) if policy is not None else None, "source_authenticity": "DECLARATIONS_ONLY",
              "registered_lot_replay": False, "mixed_execution_supported": False, "cash_and_tax_replayed": False,
              "research_only": True, "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False,
              "limitations": ["DECLARED_RECEIPTS_NOT_AUTHENTICATED", "NO_CASH_FEE_OR_TAX_REPLAY", "NO_MARKET_FILL_OR_VALUATION_CHECK",
                              "EMPTY_INITIAL_POSITIONS_ONLY", "NO_OVERLAPPING_GROUPS_OR_MECHANICAL_CONVERSIONS"]}
    if policy is None:
        return result
    validate_policy(policy)
    try:
        require(evidence["execution"].get(timeline.KEY) is not None, "共同登记回放须预注册时序来源审核")
        require(evidence["execution"]["portfolio_ledger"]["initial_positions"] == "EMPTY", "共同登记不能假定未知期初持仓为空")
        ids = sorted({row["security_id"] for row in observations})
        events, plans, _ = timeline.groups(payload["corporate_actions"], sessions, ids, evidence["execution"][timeline.KEY]["max_events"])
        bounded_groups(events, plans)
    except (ValueError, TypeError, KeyError, OverflowError) as error:
        return dict(result, status="REGISTRATION_REPLAY_GAPS", issues=[{"code": "REGISTRATION_SCOPE_INVALID", "detail": str(error)[:500]}])
    for arm, source in payload["arms"].items():
        try:
            require(timeline_report.get("arms", {}).get(arm, {}).get("status") == "DECLARED_CONTRACTS_CHECKED_ONLY", "先补齐该组时序/来源缺口，不能用回放覆盖审核失败")
            result["arms"][arm] = replay(spec, evidence, source, arm, observations, sessions, events, plans, policy)
        except (ValueError, TypeError, KeyError, OverflowError) as error:
            result["arms"][arm] = {"status": "REGISTRATION_REPLAY_GAPS", "registered_lot_replay": False,
                                  "issues": [{"code": "REGISTERED_LOTS_NOT_RECONCILED", "detail": str(error)[:500]}]}
    complete = bool(result["arms"]) and all(row["status"] == "REGISTERED_LOTS_RECONCILED_ONLY" for row in result["arms"].values())
    result.update(status="REGISTERED_LOTS_RECONCILED_ONLY" if complete else "REGISTRATION_REPLAY_GAPS", registered_lot_replay=complete)
    return result
