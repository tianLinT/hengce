"""Declared grouped corporate-action contracts. No mixed-action entitlement or cash replay."""

from collections import defaultdict
from decimal import Decimal

from register_research_protocol import require
from research_labels import digest, sourced
from research_source_audit import timestamp
from research_cash_flows import money
from research_dividends import DividendBook
from research_share_reorganizations import ShareReorganizationBook, TYPES as SHARE_TYPES
from research_bonus_entitlements import BonusEntitlementBook, TYPES as BONUS_TYPES
from research_deferred_dividend_tax import phase
from research_cash_flows import prepare as prepare_flows


KEY = "portfolio_corporate_timeline"
GROUP_FIELDS = {"group_id", "security_id", "record_date", "ex_date", "known_at_utc", "components", "source_reference"}
ENTITLEMENT_FIELDS = {"group_id", "security_id", "record_date", "eligible_quantity", "basis", "known_at_utc", "source_reference"}
COLLECTIONS = {
    "CASH_DIVIDEND": ("dividend_tax_assessments", "dividend_receipts", "dividend_tax_debits"),
    "SHARE": ("share_conversion_receipts",),
    "BONUS": ("bonus_tax_assessments", "bonus_share_receipts", "bonus_entitlement_marks", "bonus_tax_debits", "bonus_tax_revisions", "bonus_tax_refunds"),
}
FLAGS = {"CASH_DIVIDEND": ("dividend_records_complete", "dividend_tax_debits_complete"),
         "SHARE": ("share_action_records_complete",),
         "BONUS": ("bonus_records_complete", "bonus_valuation_records_complete", "bonus_tax_debits_complete",
                   "bonus_tax_revisions_complete", "bonus_tax_refunds_complete")}
CLOCKS = {"dividend_tax_assessments": ("known_at_utc", "TAX_ASSESSMENT"), "dividend_receipts": ("posted_at_utc", "DIVIDEND_PAY"),
          "dividend_tax_debits": ("posted_at_utc", "TAX_DEBIT"), "share_conversion_receipts": ("credited_at_utc", "SHARE_CREDIT"),
          "bonus_tax_assessments": ("known_at_utc", "TAX_ASSESSMENT"), "bonus_share_receipts": ("credited_at_utc", "SHARE_CREDIT"),
          "bonus_entitlement_marks": ("known_at_utc", "ENTITLEMENT_MARK"), "bonus_tax_debits": ("posted_at_utc", "TAX_DEBIT"),
          "bonus_tax_revisions": ("known_at_utc", "TAX_REVISION"), "bonus_tax_refunds": ("posted_at_utc", "TAX_REFUND")}
CASH = {"DIVIDEND_PAY", "TAX_DEBIT", "TAX_REFUND", "EXTERNAL_FLOW"}


def validate_policy(policy):
    require(isinstance(policy, dict) and set(policy) == {"schema_version", "mode", "group_basis", "max_events", "max_timeline_rows"}
            and policy["schema_version"] == "hengce.quant.corporate-timeline-policy.v1"
            and policy["mode"] == "AUDIT_ONLY_NO_MIXED_EXECUTION"
            and policy["group_basis"] == "EXPLICIT_COMPLETE_COMPONENT_GROUPS", "公司行为时序审核政策格式或模式不支持")
    require(type(policy["max_events"]) is int and 1 <= policy["max_events"] <= 100, "时序审核仅支持1～100个公司行为")
    require(type(policy["max_timeline_rows"]) is int and 100 <= policy["max_timeline_rows"] <= 10000, "时序审核记录预算须为100～10000")


def text(value):
    require(isinstance(value, str) and 0 < len(value.strip()) <= 1000, "公司行为分组身份/来源缺失")


def domain(kind):
    return "SHARE" if kind in SHARE_TYPES else "BONUS" if kind in BONUS_TYPES else "CASH_DIVIDEND" if kind == "CASH_DIVIDEND" else None


def groups(corporate, sessions, ids, limit):
    coverage = sourced(corporate, "coverage")
    require(isinstance(coverage, dict) and coverage.get("complete") is True and coverage.get("security_ids") == ids
            and coverage.get("start_date") == sessions[0] and coverage.get("end_date") == sessions[-1], "公司行为覆盖声明须完整绑定共同标的/区间")
    actions, declared = sourced(corporate, "events"), sourced(corporate, "corporate_action_groups")
    require(isinstance(actions, list) and len(actions) <= limit and isinstance(declared, list) and len(declared) <= limit, "公司行为或分组数量超过有界预算")
    events, mapping, plans, components, pairs = {}, {}, {}, set(), set()
    for event in actions:
        require(isinstance(event, dict) and domain(event.get("type")) is not None, "公司行为时序含未知/未支持事件类型")
        key = event.get("event_id")
        text(key)
        require(key not in events, "跨类型公司行为ID重复，不能分别记账")
        events[key] = event
    for group in declared:
        require(isinstance(group, dict) and set(group) == GROUP_FIELDS, "公司行为分组字段不完整")
        key = group["group_id"]
        text(key)
        text(group["source_reference"])
        require(key not in plans and type(group["security_id"]) is int and group["security_id"] in ids, "公司行为分组重复或证券越界")
        pair = (group["security_id"], group["record_date"], group["ex_date"])
        require(group["record_date"] in sessions and group["ex_date"] in sessions and pair not in pairs,
                "同证券登记/除权区间须合为一个明确方案，不能拆组重复声明")
        pairs.add(pair)
        require(timestamp(group["known_at_utc"]) <= timestamp(group["record_date"] + "T07:00:00Z"), "方案组成须在登记收盘前可知")
        rows, roles = group["components"], set()
        require(isinstance(rows, list) and 0 < len(rows) <= 5, "公司行为分组须列出完整有界组成")
        for row in rows:
            require(isinstance(row, dict) and set(row) == {"event_id", "role", "component_source_id"}, "公司行为组成字段不完整")
            event = events.get(row["event_id"])
            require(event is not None and row["event_id"] not in mapping and row["role"] == event["type"] and row["role"] not in roles,
                    "公司行为组成遗漏/重复或类型身份不符")
            text(row["component_source_id"])
            require(row["component_source_id"] not in components, "同一上游权益组成不能映射多个事件")
            require((event["security_id"], event["record_date"], event.get("ex_date", event.get("effective_date"))) == pair,
                    "方案组成证券/登记/除权日期不一致")
            components.add(row["component_source_id"])
            roles.add(row["role"])
            mapping[row["event_id"]] = key
        plans[key] = group
    require(set(mapping) == set(events), "方案组成须恰好覆盖全部原事件，不能丢弃不支持组成")
    return events, plans, mapping


def account(source, events, plans, mapping, sessions, calendar, ids, budget):
    rows = sourced(source, "corporate_action_entitlements")
    require(isinstance(rows, list) and len(rows) == len(plans), "须声明全部方案的登记口径，含零权益")
    entitlements = {}
    for row in rows:
        require(isinstance(row, dict) and set(row) == ENTITLEMENT_FIELDS, "方案登记口径字段不完整")
        key = row["group_id"]
        require(key in plans and key not in entitlements and row["basis"] == "RECORD_CLOSE_PRE_ACTION_SHARES", "登记口径重复/越界或使用事后股数")
        plan = plans[key]
        require(type(row["security_id"]) is int and row["security_id"] == plan["security_id"] and row["record_date"] == plan["record_date"], "登记口径与方案身份不符")
        require(type(row["eligible_quantity"]) is int and 0 <= row["eligible_quantity"] <= 10 ** 15, "方案登记股数须为有界非负整数")
        require(timestamp(plan["record_date"] + "T07:00:00Z") <= timestamp(row["known_at_utc"])
                <= timestamp(plan["ex_date"] + "T01:00:00Z"), "登记口径须在收盘后、除权日初切片前可见")
        text(row["source_reference"])
        entitlements[key] = row
    require(set(entitlements) == set(plans), "不能遗漏零权益或不利方案")
    categories = {domain(event["type"]) for event in events.values()}
    cached, facts, components, receipt_ids, issues = {}, [], [], set(), []
    visible = sourced(source, "corporate_action_receipt_visibility")
    require(isinstance(visible, list) and len(visible) <= budget, "回执可见时间声明超过预算或格式无效")
    visibility, used_visibility = {}, set()
    for row in visible:
        require(isinstance(row, dict) and set(row) == {"collection", "record_id", "known_at_utc", "source_reference"}, "回执可见时间声明字段不完整")
        require(isinstance(row["collection"], str) and row["collection"] in set(CLOCKS) | {"cash_flows"}, "回执可见时间声明类型越界")
        text(row["record_id"])
        text(row["source_reference"])
        timestamp(row["known_at_utc"])
        key = (row["collection"], row["record_id"])
        require(key not in visibility, "回执可见时间重复")
        visibility[key] = row["known_at_utc"]

    def fact(kind, clock, event=None, record_id=None, known=None):
        timestamp(clock)
        if known is not None:
            require(timestamp(known) >= timestamp(clock), "回执可见时间不能早于实际发生")
        require(len(facts) < budget, "公司行为时序记录超过冻结预算")
        facts.append({"kind": kind, "occurred_at_utc": clock, "known_at_utc": known,
                      "event_id": event, "security_id": events[event]["security_id"] if event else None, "record_id": record_id})

    def receipt_known(field, row, record_id, clock):
        known = row.get("receipt_known_at_utc", row.get("known_at_utc"))
        key = (field, record_id)
        if key in visibility:
            require(known is None or known == visibility[key], "独立可见时间声明与原回执冲突")
            known = visibility[key]
            used_visibility.add(key)
        if known is None:
            issues.append({"code": "RECEIPT_VISIBILITY_MISSING", "collection": field, "record_id": record_id})
        else:
            require(timestamp(known) >= timestamp(clock) and phase(known) == phase(clock), "实际回执须在同日同阶段可见，不追认过去可用")
        return known

    for key, plan in sorted(plans.items()):
        for kind, clock in (("GROUP_TERMS_KNOWN", plan["known_at_utc"]), ("RECORD_CLOSE", plan["record_date"] + "T07:00:00Z"),
                            ("REGISTER_SOURCE_VISIBLE", entitlements[key]["known_at_utc"])):
            fact(kind, clock, record_id=key, known=clock if kind != "RECORD_CLOSE" else None)
            facts[-1].update(group_id=key, security_id=plan["security_id"])
    for category in sorted(categories):
        for flag in FLAGS[category]:
            require(source.get(flag) is True, "公司行为组成来源完整性未知：" + flag)
        for field in COLLECTIONS[category]:
            values = sourced(source, field)
            require(isinstance(values, list) and len(values) <= budget, "公司行为组成来源格式/数量超过预算")
            for row in values:
                require(isinstance(row, dict) and row.get("event_id") in events and domain(events[row["event_id"]]["type"]) == category,
                        "公司行为回执越界或跨类型挪用")
            cached[field] = values
    for category, fields in COLLECTIONS.items():
        for field in fields:
            if field not in cached and (field in source or field + "_sha256" in source):
                require(sourced(source, field) == [], "无对应事件类型却存在组成回执，不能静默遗漏")
    for identity, event in events.items():
        category, plan = domain(event["type"]), plans[mapping[identity]]
        quantity = entitlements[mapping[identity]]["eligible_quantity"]
        part = {"source_reference": source["source_reference"]}
        for flag in FLAGS[category]:
            part[flag] = source[flag]
        for field in COLLECTIONS[category]:
            part[field] = [row for row in cached[field] if row["event_id"] == identity]
            part[field + "_sha256"] = digest(part[field])
        if category == "CASH_DIVIDEND":
            book = DividendBook([event], part, sessions, calendar, ids, deferred=True)
            receipt, tax = book.receipts.get(identity), book.taxes.get(identity)
            due = event["pay_date"]
            if receipt:
                gross = money(Decimal(str(event["gross_cash_per_share_cny"])) * quantity)
                require(Decimal(str(receipt["gross_cny"])) == gross, "现金分红不能使用送转后的股数计算")
        elif category == "SHARE":
            book = ShareReorganizationBook([event], part, sessions, calendar, ids)
            receipt, tax, due = book.receipts.get(identity), None, event["effective_date"]
            if receipt:
                require(sum(row["before_quantity"] for row in receipt["lot_conversions"]) == quantity, "拆并前批次总数与共同登记股数不符")
                for row in receipt["lot_conversions"]:
                    scaled = row["before_quantity"] * event["ratio_numerator"]
                    require(scaled % event["ratio_denominator"] == 0 and scaled // event["ratio_denominator"] == row["after_quantity"], "拆并实际股数不符或逐批次有碎股")
        else:
            book = BonusEntitlementBook([event], part, sessions, calendar, ids, [], valued=True, deferred=True, revised=True)
            receipt, tax, due = book.receipts.get(identity), book.taxes.get(identity), event["credit_date"]
            scaled = quantity * event["bonus_numerator"]
            require(scaled % event["bonus_denominator"] == 0, "送转共同登记口径存在碎股")
            if receipt:
                require(sum(row["eligible_quantity"] for row in receipt["lot_allocations"]) == quantity, "送转分配与共同登记股数不符")
                for row in receipt["lot_allocations"]:
                    before = row["eligible_quantity"] * event["bonus_numerator"]
                    require(before % event["bonus_denominator"] == 0 and before // event["bonus_denominator"] == row["bonus_quantity"], "送转实际股数不符或逐批次有碎股")
            require(all(row["bonus_quantity"] == scaled // event["bonus_denominator"] for row in part["bonus_entitlement_marks"]), "送转估值不能使用其他登记权益")
        require(not tax or tax["eligible_quantity"] == quantity, "组成税务评估与共同登记股数不符")
        require((receipt is not None) == (quantity > 0 and due in sessions), "到期组成缺实际回执或零权益挪用他人回执")
        recognition = event.get("recognition_at_utc", event["effective_date"] + "T01:00:00Z" if category == "SHARE" else None)
        require(timestamp(entitlements[mapping[identity]]["known_at_utc"]) <= timestamp(recognition), "共同登记口径晚于组成权益确认")
        fact("TERMS_KNOWN", event["terms_known_at_utc"], identity, known=event["terms_known_at_utc"])
        fact("RECOGNITION", recognition, identity, known=recognition)
        components.append({"event_id": identity, "group_id": mapping[identity], "declared_eligible_quantity": quantity,
                           "normalized_component_slice_sha256": digest(part), "actual_entitlement_replay": False})
    for field, values in cached.items():
        clock_field, kind = CLOCKS[field]
        for row in values:
            record_id = next((row[key] for key in ("receipt_id", "debit_id", "refund_id", "revision_id", "mark_id") if key in row), None)
            if kind in CASH or kind == "SHARE_CREDIT":
                require(record_id not in receipt_ids, "跨组成实际回执ID重复，不能重复结算")
                receipt_ids.add(record_id)
            known = (receipt_known(field, row, record_id, row[clock_field]) if kind in CASH or kind == "SHARE_CREDIT" else row[clock_field])
            fact(kind, row[clock_field], row["event_id"], record_id, known)
            facts[-1]["known_at_utc"] = known
    orders, flows = sourced(source, "orders"), sourced(source, "cash_flows")
    require(isinstance(orders, list) and isinstance(flows, list) and len(orders) + len(flows) <= budget, "订单/外部资金数量超过时序预算")
    order_ids, prior_order, prior_execution = set(), None, None
    for row in orders:
        require(isinstance(row, dict) and row.get("date") in sessions and type(row.get("security_id")) is int
                and row["security_id"] in ids and row.get("side") in ("BUY", "SELL")
                and type(row.get("quantity")) is int and 0 < row["quantity"] <= 10 ** 15
                and type(row.get("sequence")) is int and row["sequence"] > 0, "时序订单身份/股数/日期或顺序无效")
        text(row.get("order_id"))
        key = (row["date"], row["sequence"])
        require(row["order_id"] not in order_ids and (prior_order is None or key > prior_order), "时序订单重复或实际顺序倒退")
        order_ids.add(row["order_id"])
        prior_order = key
        require(timestamp(row["date"] + "T01:00:00Z") <= timestamp(row.get("executed_at_utc")) <= timestamp(row["date"] + "T07:00:00Z"),
                "时序订单须有日初切片之后、收盘前的实际执行时间")
        execution = timestamp(row["executed_at_utc"])
        require(prior_execution is None or execution >= prior_execution, "订单序号与实际执行时间倒退，不能按显示排序修复")
        prior_execution = execution
        fact("ORDER", row.get("executed_at_utc"), record_id=row.get("order_id"))
        facts[-1].update(order_sequence=row["sequence"], security_id=row["security_id"])
    if flows:
        require(source.get("cash_flows_complete") is True, "外部资金完整性未知")
        prepare_flows(flows, sessions, orders)
    for row in flows:
        require(row.get("flow_id") not in receipt_ids, "外部资金与公司行为复用同一现金身份")
        receipt_ids.add(row.get("flow_id"))
        known = receipt_known("cash_flows", row, row.get("flow_id"), row.get("posted_at_utc"))
        fact("EXTERNAL_FLOW", row.get("posted_at_utc"), record_id=row.get("flow_id"), known=known)
        facts[-1]["known_at_utc"] = known
    require(used_visibility == set(visibility), "回执可见时间声明存在未使用/错绑记录")
    collisions, buckets = [], defaultdict(list)
    for row in facts:
        if row["kind"] in CASH | {"SHARE_CREDIT", "TAX_ASSESSMENT", "TAX_REVISION"}:
            buckets[row["occurred_at_utc"]].append(row)
    for clock, rows in buckets.items():
        if len(rows) > 1 and (any(row["kind"] in CASH for row in rows) or len({row["security_id"] for row in rows}) < len(rows)):
            collisions.append({"code": "SAME_INSTANT_COMPONENT_ORDER_UNKNOWN", "occurred_at_utc": clock,
                               "records": [{"kind": row["kind"], "event_id": row["event_id"], "record_id": row["record_id"]} for row in rows]})
    issues += sorted(collisions, key=lambda row: row["occurred_at_utc"])
    return {"status": "DECLARED_TIMELINE_GAPS" if issues else "DECLARED_CONTRACTS_CHECKED_ONLY",
            "source_sha256": digest(source), "entitlements_sha256": digest(source["corporate_action_entitlements"]),
            "components": components, "facts": sorted(facts, key=lambda row: (row["occurred_at_utc"], row["kind"], row["event_id"] or "", row.get("order_sequence", 0), row["record_id"] or "")),
            "issues": issues, "actual_entitlement_replay": False}


def audit(evidence, payload, sessions, calendar, ids):
    policy = evidence["execution"].get(KEY)
    result = {"schema_version": "hengce.quant.corporate-timeline-audit.v1", "status": "NOT_CONFIGURED", "arms": {},
              "policy_sha256": digest(policy) if policy is not None else None, "source_authenticity": "DECLARATIONS_ONLY",
              "mixed_execution_supported": False, "actual_entitlement_replay": False,
              "display_order_is_not_execution_order": True,
              "limitations": ["REGISTER_QUANTITY_IS_DECLARED_NOT_RECONCILED_TO_ACTUAL_LOTS", "NO_MIXED_ENTITLEMENT_OR_CASH_REPLAY",
                              "COMPONENT_SLICES_ARE_DERIVED_NOT_PROVIDER_ORIGINALS"],
              "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False}
    if policy is None:
        return result
    validate_policy(policy)
    corporate = payload.get("corporate_actions", {})
    try:
        events, plans, mapping = groups(corporate, sessions, ids, policy["max_events"])
    except (ValueError, TypeError, KeyError, OverflowError) as error:
        return dict(result, status="DECLARED_TIMELINE_GAPS", issues=[{"code": "CORPORATE_GROUP_CONTRACT_INVALID", "detail": str(error)[:500]}])
    result.update(groups_sha256=digest(corporate["corporate_action_groups"]), event_types=sorted({row["type"] for row in events.values()}),
                  declared_group_count=len(plans), mixed_event_types=len({row["type"] for row in events.values()}) > 1)
    for arm, source in payload["arms"].items():
        try:
            result["arms"][arm] = account(source, events, plans, mapping, sessions, calendar, ids, policy["max_timeline_rows"])
        except (ValueError, TypeError, KeyError, OverflowError) as error:
            result["arms"][arm] = {"status": "DECLARED_TIMELINE_GAPS", "issues": [{"code": "ACCOUNT_COMPONENT_CONTRACT_INVALID", "detail": str(error)[:500]}], "actual_entitlement_replay": False}
    result["status"] = ("DECLARED_CONTRACTS_CHECKED_ONLY" if all(row["status"] == "DECLARED_CONTRACTS_CHECKED_ONLY" for row in result["arms"].values()) else "DECLARED_TIMELINE_GAPS")
    return result
