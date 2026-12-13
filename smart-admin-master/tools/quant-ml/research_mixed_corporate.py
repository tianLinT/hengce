"""Bounded declared cash-dividend/bonus accounting policy, never formal adoption."""

from register_research_protocol import require
from research_source_audit import timestamp


POLICY = "REGISTERED_CASH_DIVIDEND_AND_INTEGER_BONUS"
LOT_FIELDS = ("security_id", "observation_date", "date", "remaining", "sellable_from", "parent_lot_id", "bonus_event_id", "credited_at_utc")
COLLECTIONS = {"DIVIDEND": ("dividend_receipts", "receipt_id"), "TAX_DEBIT": ("dividend_tax_debits", "debit_id"),
               "BONUS_TAX_DEBIT": ("bonus_tax_debits", "debit_id"), "BONUS_TAX_REFUND": ("bonus_tax_refunds", "refund_id"),
               "EXTERNAL": ("cash_flows", "flow_id")}


def guard(checks, corporate):
    require(isinstance(checks, dict) and checks.get("timeline") == "DECLARED_CONTRACTS_CHECKED_ONLY"
            and checks.get("registration") == "REGISTERED_LOTS_RECONCILED_ONLY",
            "混合账本必须先通过冻结的时序来源与实际登记批次核对")
    for group in corporate["corporate_action_groups"]:
        require(sum(row["role"] in ("BONUS_SHARES", "CAPITALIZATION_SHARES") for row in group["components"]) <= 1,
                "混合账本首批每方案最多一个送股/转增组成，不猜测多种新增股份的联合单位")


def known_at(kind, row, clock, source):
    if kind not in COLLECTIONS:
        return clock
    collection, id_field = COLLECTIONS[kind]
    identity = row[id_field]
    declared = [item["known_at_utc"] for item in source["corporate_action_receipt_visibility"]
                if item["collection"] == collection and item["record_id"] == identity]
    native = row.get("known_at_utc", row.get("receipt_known_at_utc"))
    require(len(declared) <= 1 and (not declared or native is None or native == declared[0]), "混合现金回执可见时间冲突")
    value = declared[0] if declared else native
    require(value is not None and timestamp(value) >= timestamp(clock), "混合现金回执缺实际可见时间或早于发生")
    return value


def ordered(movements, source):
    """Never use category sort order as proof of causality or spend future cash."""
    rows = sorted(movements, key=lambda item: item[0])
    previous = None
    for clock, kind, _, row in rows:
        timestamp(clock)
        require(previous is None or timestamp(previous) < timestamp(clock),
                "混合事项同秒或上一回执尚不可见，不猜先后、不借后续退款/入金")
        previous = known_at(kind, row, clock, source)
    return rows


def reconcile_ending_lots(ending_lots, registration):
    def normalized(lots):
        return {identity: {key: row.get(key) for key in LOT_FIELDS} for identity, row in lots.items() if row["remaining"] > 0}
    actual = {row["buy_order_id"]: row for row in ending_lots}
    require(len(actual) == len(ending_lots) and normalized(actual) == normalized(registration["closing_lots"]),
            "混合账本与独立登记回放的期末批次不一致，不能继续比较收益")
