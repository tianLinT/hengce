"""Explicit external receipts after close. Not dividends, trade proceeds, or intraday flows."""

from datetime import timedelta
from decimal import Decimal, ROUND_HALF_UP

from register_research_protocol import canonical, day, number, require
from research_labels import sourced
from research_source_audit import timestamp


POLICY = "END_SESSION_EXTERNAL_RECEIPTS_TWR"
FIELDS = {"flow_id", "date", "sequence", "kind", "timing", "currency", "amount_cny", "posted_at_utc", "source_reference"}
ECONOMIC_FIELDS = ("date", "sequence", "kind", "timing", "currency", "amount_cny")


def money(value):
    require(value.is_finite() and abs(value) <= Decimal("1000000000000"), "外部资金金额超过有界范围")
    return value.quantize(Decimal(".01"), rounding=ROUND_HALF_UP)


def prepare(flows, sessions, orders):
    require(isinstance(flows, list) and len(flows) <= 1000, "外部资金回执须为最多1000项的完整清单")
    identities, by_date, previous, previous_posted = set(), {}, None, None
    for row in flows:
        require(isinstance(row, dict) and set(row) == FIELDS, "资金回执字段不完整或存在未支持的声明")
        identity = row["flow_id"]
        require(isinstance(identity, str) and 0 < len(identity.strip()) <= 160 and identity not in identities, "资金回执ID无效或重复")
        identities.add(identity)
        require(row["date"] in sessions[1:] and type(row["sequence"]) is int and row["sequence"] > 0,
                "资金须在完整窗口内且晚于首观察日，实际顺序须明确")
        require(row["kind"] in ("DEPOSIT", "WITHDRAWAL") and row["timing"] == "AFTER_SESSION_CLOSE"
                and row["currency"] == "CNY", "仅支持明确人民币外部入金/出金，不能混入分红、交易款或盘中资金")
        require(isinstance(row["source_reference"], str) and 0 < len(row["source_reference"].strip()) <= 200, "资金回执缺少来源引用")
        number(row["amount_cny"], "资金回执金额", strictly_positive=True)
        amount = Decimal(str(row["amount_cny"]))
        require(amount == money(amount), "外部资金回执金额须精确到分")
        posted = timestamp(row["posted_at_utc"])
        require(posted > timestamp(row["date"] + "T07:00:00Z")
                and (posted + timedelta(hours=8)).date() == day(row["date"]), "仅支持同一上海业务日收盘后到账的资金")
        key = (row["date"], row["sequence"])
        require((previous is None or key > previous) and (previous_posted is None or posted >= previous_posted), "资金回执必须按实际日期/顺序和到账时刻递增")
        previous, previous_posted = key, posted
        by_date.setdefault(row["date"], []).append(row)
    if flows:
        # Without explicit fill times, a close convention cannot prove that funding followed all trades.
        for order in orders:
            require(isinstance(order, dict) and order.get("date") in sessions, "资金核算订单日期无效")
            executed = timestamp(order.get("executed_at_utc"))
            require((executed + timedelta(hours=8)).date() == day(order["date"])
                    and executed <= timestamp(order["date"] + "T07:00:00Z"), "外部资金窗口须有同日收盘前完整成交时间，不能使用收盘后资金成交")
    return by_date


def common_schedule(sources):
    schedules = []
    for source in sources.values():
        flows = sourced(source, "cash_flows")
        require(isinstance(flows, list) and all(isinstance(row, dict) for row in flows), "四组外部资金清单无效")
        economic = []
        for row in flows:
            number(row.get("amount_cny"), "共同资金金额", strictly_positive=True)
            amount = Decimal(str(row["amount_cny"]))
            require(amount == money(amount), "共同资金金额须精确到分")
            economic.append(dict({key: row.get(key) for key in ECONOMIC_FIELDS}, amount_cny=str(money(amount))))
        schedules.append(canonical(economic))
    require(len(set(schedules)) == 1, "四组须使用相同日期/顺序/方向/金额的外部资金安排，不能混比不同融资条件")


def settle(rows, cash, noncash_value):
    settled, net = [], Decimal(0)
    for row in rows:
        signed = Decimal(str(row["amount_cny"])) * (1 if row["kind"] == "DEPOSIT" else -1)
        cash = money(cash + signed)
        require(cash >= 0, "出金现金不足；不能用未卖出股票、下一日卖出或之后入金垫付")
        if noncash_value is not None:
            require(cash + noncash_value > 0, "出金后净值不得清零；本批不支持清算后重新开户")
        net += signed
        settled.append(dict(row, signed_amount_cny=float(signed), cash_after_cny=float(cash)))
    return cash, net, settled
