"""Declared whole-share bonus rights; no imputed prices, exemption, cash, or adoption."""

from copy import deepcopy
from datetime import timedelta
from decimal import Decimal

from register_research_protocol import day, number, require
from research_labels import sourced
from research_source_audit import timestamp
from research_bonus_valuations import BonusValuationBook
from research_bonus_tax import BonusTaxLedger
from research_bonus_tax_revisions import RevisedBonusTaxLedger


POLICY = "EXACT_INTEGER_BONUS_ENTITLEMENT_RECEIPTS"
VALUED_POLICY = "EXACT_INTEGER_BONUS_EXPLICIT_GROSS_MARKS"
TYPES = ("BONUS_SHARES", "CAPITALIZATION_SHARES")
EVENT_FIELDS = {"event_id", "type", "security_id", "record_date", "ex_date", "credit_date",
                "bonus_numerator", "bonus_denominator", "recognition_at_utc", "terms_known_at_utc", "source_reference"}
RECEIPT_FIELDS = {"receipt_id", "event_id", "credited_at_utc", "receipt_known_at_utc", "tradable_from_date",
                  "lot_allocations", "cash_effect_cny", "source_reference"}
TAX_FIELDS = {"event_id", "eligible_quantity", "final_tax_cny", "known_at_utc", "source_reference"}


def reference(value):
    require(isinstance(value, str) and 0 < len(value.strip()) <= 1000, "送转来源引用缺失或过长")


class BonusEntitlementBook:
    def __init__(self, actions, source, sessions, calendar, security_ids, order_ids, valued=False, deferred=False, revised=False):
        self.events, self.recorded, self.pending, self.unknown_tax = {}, {}, {}, {}
        self.accruals, self.credits, self.history = [], [], []
        self.sessions, self.calendar, self.order_ids = sessions, calendar, set(order_ids)
        require(isinstance(actions, list) and len(actions) <= 1000, "送转事件数量无效")
        occupied = {}
        for original in actions:
            require(isinstance(original, dict) and set(original) == EVENT_FIELDS and original.get("type") in TYPES,
                    "仅支持完整的纯送股/资本公积转增事件")
            event = deepcopy(original)
            identity = event["event_id"]
            require(isinstance(identity, str) and 0 < len(identity.strip()) <= 160 and identity not in self.events, "送转事件ID无效或重复")
            security = event["security_id"]
            require(type(security) is int and security in security_ids, "送转证券越界")
            record, ex, credit = (event[key] for key in ("record_date", "ex_date", "credit_date"))
            require(record in sessions and ex in sessions and credit in calendar and record < ex <= credit
                    and calendar.index(ex) == calendar.index(record) + 1, "须完整捕捉登记及下一交易日除权；到账日须有冻结日历依据")
            for prior_record, prior_credit in occupied.get(security, []):
                require(credit < prior_record or prior_credit < record, "同证券送转登记/到账窗口重叠，本批不推断未到账权益再分配")
            occupied.setdefault(security, []).append((record, credit))
            require(all(type(event[key]) is int and 1 <= event[key] <= 10000 for key in ("bonus_numerator", "bonus_denominator")),
                    "每旧股新增股数比例须为有界正整数分数")
            known, recognition = timestamp(event["terms_known_at_utc"]), timestamp(event["recognition_at_utc"])
            require(known <= timestamp(record + "T07:00:00Z") < recognition <= timestamp(ex + "T01:00:00Z")
                    and (recognition + timedelta(hours=8)).date() == day(ex), "送转条款须登记收盘前可见，权益于除权日盘前确认")
            reference(event["source_reference"])
            self.events[identity] = event
        self.receipts, self.taxes, receipt_ids = {}, {}, set()
        receipts, taxes = sourced(source, "bonus_share_receipts"), sourced(source, "bonus_tax_assessments")
        require(isinstance(receipts, list) and len(receipts) <= 1000 and isinstance(taxes, list) and len(taxes) <= 1000,
                "送转到账/税务清单无效")
        for original in receipts:
            require(isinstance(original, dict) and set(original) == RECEIPT_FIELDS
                    and isinstance(original.get("event_id"), str) and original["event_id"] in self.events
                    and original["event_id"] not in self.receipts, "送转到账重复/越界或字段不完整")
            receipt = deepcopy(original)
            identity, event = receipt["receipt_id"], self.events[receipt["event_id"]]
            require(isinstance(identity, str) and 0 < len(identity.strip()) <= 160 and identity not in receipt_ids, "送转回执ID无效或重复")
            receipt_ids.add(identity)
            credit = event["credit_date"]
            require(credit in sessions, "不接收研究窗口之后的到账回执")
            posted, known = timestamp(receipt["credited_at_utc"]), timestamp(receipt["receipt_known_at_utc"])
            require(timestamp(event["recognition_at_utc"]) <= posted <= known <= timestamp(credit + "T01:00:00Z")
                    and (posted + timedelta(hours=8)).date() == day(credit), "仅支持到账日盘前实际到账且整份回执当时可见")
            require(receipt["tradable_from_date"] in calendar and receipt["tradable_from_date"] >= credit,
                    "送转上市可卖日须有依据且不早于到账日")
            number(receipt["cash_effect_cny"], "送转现金影响")
            require(receipt["cash_effect_cny"] == 0, "本批不忽略非零现金、费用、碎股补偿或税款扣收")
            reference(receipt["source_reference"])
            rows, seen = receipt["lot_allocations"], set()
            require(isinstance(rows, list) and 0 < len(rows) <= 20000, "送转须提供全部登记批次分配")
            for row in rows:
                require(isinstance(row, dict) and set(row) == {"parent_lot_id", "eligible_quantity", "bonus_quantity"}
                        and isinstance(row["parent_lot_id"], str) and row["parent_lot_id"].strip()
                        and row["parent_lot_id"] not in seen, "送转原批次重复或格式无效")
                seen.add(row["parent_lot_id"])
                require(all(type(row[key]) is int and 0 < row[key] <= 10 ** 15 for key in ("eligible_quantity", "bonus_quantity")),
                        "登记和新增股数须为有界正整数")
            self.receipts[receipt["event_id"]] = receipt
        for original in taxes:
            require(isinstance(original, dict) and set(original) == TAX_FIELDS and isinstance(original.get("event_id"), str)
                    and original["event_id"] in self.events and original["event_id"] not in self.taxes, "送转税务评估重复/越界或字段缺失")
            tax = deepcopy(original)
            require(type(tax["eligible_quantity"]) is int and 0 <= tax["eligible_quantity"] <= 10 ** 15, "送转税务登记股数无效")
            number(tax["final_tax_cny"], "送转最终税额")
            amount = Decimal(str(tax["final_tax_cny"]))
            require(amount <= Decimal("1e12") and amount == amount.quantize(Decimal(".01")), "送转最终税额须为有界、精确到分的金额")
            require(deferred or tax["final_tax_cny"] == 0, "首批只支持账户有据的最终零税，非零及递延扣税待独立实现")
            timestamp(tax["known_at_utc"])
            reference(tax["source_reference"])
            self.taxes[tax["event_id"]] = tax
        self.valuations = BonusValuationBook(source, self.events, sessions) if valued else None
        tax_class = RevisedBonusTaxLedger if revised else BonusTaxLedger
        self.deferred_tax = tax_class(source, self.events, self.taxes, self.receipts, sessions, calendar) if deferred else None
        if self.deferred_tax is not None:
            self.unknown_tax = self.deferred_tax.current_unknown

    def record_close(self, date, lots):
        for identity, event in self.events.items():
            if event["record_date"] != date:
                continue
            self.recorded[identity] = {key: deepcopy(lot) for key, lot in lots.items()
                                       if lot["security_id"] == event["security_id"] and lot["remaining"] > 0}
            quantities = [lot["remaining"] for lot in self.recorded[identity].values()]
            require(sum(quantities) <= 10 ** 15, "送转登记账户股数超过有界范围")
            require(all(quantity * event["bonus_numerator"] % event["bonus_denominator"] == 0 for quantity in quantities),
                    "送转逐批次有碎股，本批不舍入、不跨批次分摊或生成现金替代")
            tax = self.taxes.get(identity)
            if tax is not None:
                require(tax["eligible_quantity"] == sum(quantities), "送转税务与实际登记股数不一致")
                require(quantities or tax["final_tax_cny"] == 0, "零登记权益不能产生他人送转税负")
            require(bool(quantities) or identity not in self.receipts, "零登记权益不能注入他人送转股份")

    def open_session(self, date, lots, orders):
        known_at = None
        for identity, event in self.events.items():
            if event["ex_date"] == date:
                recorded = self.recorded[identity]
                quantity = sum(lot["remaining"] for lot in recorded.values())
                if not quantity:
                    continue
                tax = self.taxes.get(identity)
                if self.deferred_tax is not None:
                    self.deferred_tax.accrue(identity, quantity)
                elif tax is None or timestamp(tax["known_at_utc"]) > timestamp(event["recognition_at_utc"]):
                    self.unknown_tax[identity] = "TAX_MISSING_OR_LATE_NOT_BACKFILLED"
                claims = {key: lot["remaining"] * event["bonus_numerator"] // event["bonus_denominator"]
                          for key, lot in recorded.items()}
                require(sum(claims.values()) <= 10 ** 15, "送转新增股数超过有界范围")
                self.pending[identity] = claims
                self.accruals.append({"event_id": identity, "date": date, "security_id": event["security_id"],
                                      "eligible_quantity": quantity, "bonus_quantity": sum(claims.values()),
                                      "recognition_at_utc": event["recognition_at_utc"], "valuation_cny": None})
                known_at = max(known_at or event["recognition_at_utc"], event["recognition_at_utc"])
            if event["credit_date"] != date or identity not in self.pending:
                continue
            require(identity in self.receipts, "已登记权益到期须有实际送转到账回执，不能假定自动入账")
            receipt, claims = self.receipts[identity], self.pending[identity]
            rows = {row["parent_lot_id"]: row for row in receipt["lot_allocations"]}
            require(set(rows) == set(claims), "送转回执须覆盖全部登记批次，不使用到账时余股代替登记股数")
            new_lots = {}
            for parent, quantity in claims.items():
                original, row = self.recorded[identity][parent], rows[parent]
                require(row["eligible_quantity"] == original["remaining"] and row["bonus_quantity"] == quantity,
                        "送转回执股数与登记权益/冻结比例不一致")
                lot_id = "BONUS:" + identity + ":" + parent
                require(lot_id not in lots and lot_id not in self.order_ids, "送转派生批次与已有批次/订单身份冲突")
                require(receipt["tradable_from_date"] >= original.get("sellable_from", original["date"]),
                        "送转回执不能提前解除原登记批次的不可卖限制")
                new_lots[lot_id] = {"security_id": event["security_id"], "observation_date": original["observation_date"],
                                    "date": original["date"], "remaining": quantity, "sellable_from": receipt["tradable_from_date"],
                                    "parent_lot_id": parent, "bonus_event_id": identity, "credited_at_utc": receipt["credited_at_utc"]}
            require(sum(lot["remaining"] for lot in lots.values() if lot["security_id"] == event["security_id"])
                    + sum(claims.values()) <= 10 ** 15, "送转到账后账户股数超过有界范围")
            require(len(lots) + len(new_lots) <= 20000, "送转到账后批次数量超过有界范围")
            lots.update(new_lots)
            del self.pending[identity]
            self.credits.append({"event_id": identity, "receipt_id": receipt["receipt_id"], "date": date,
                                 "security_id": event["security_id"], "credited_at_utc": receipt["credited_at_utc"],
                                 "receipt_known_at_utc": receipt["receipt_known_at_utc"], "tradable_from_date": receipt["tradable_from_date"],
                                 "total_credited_quantity": sum(claims.values()), "new_lot_ids": list(new_lots),
                                 "lot_allocations": deepcopy(receipt["lot_allocations"]), "source_authenticity": "DECLARATIONS_ONLY"})
            known_at = max(known_at or receipt["receipt_known_at_utc"], receipt["receipt_known_at_utc"])
        for order in orders:
            require(timestamp(date + "T01:00:00Z") <= timestamp(order.get("executed_at_utc")) <= timestamp(date + "T07:00:00Z"),
                    "送转窗口订单须有日初切片后、收盘前的实际执行时间")
        return known_at

    def snapshot(self, date):
        pending = [{"event_id": identity, "security_id": self.events[identity]["security_id"],
                    "bonus_quantity": sum(rows.values()), "valuation_cny": None} for identity, rows in sorted(self.pending.items())]
        known_at, total = None, Decimal(0)
        for row in pending:
            mark = self.valuations.take(row["event_id"], date, row["bonus_quantity"]) if self.valuations else None
            if mark is not None:
                row.update(valuation_cny=mark["gross_value_cny"], mark_id=mark["mark_id"], known_at_utc=mark["known_at_utc"])
                total += Decimal(str(mark["gross_value_cny"]))
                known_at = max(known_at or mark["known_at_utc"], mark["known_at_utc"])
        valuations_known = all(row["valuation_cny"] is not None for row in pending)
        known = valuations_known and not self.unknown_tax
        if not known:
            self.history.append({"date": date, "pending_event_ids": [row["event_id"] for row in pending],
                                 "unknown_tax_event_ids": sorted(self.unknown_tax)})
        return {"pending_entitlements": pending, "unknown_tax_event_ids": sorted(self.unknown_tax), "net_assets_known": known,
                "gross_entitlement_value_cny": float(total) if valuations_known else None, "value_known_at_utc": known_at}

    def unit_events(self):
        return [{"event_id": event["event_id"], "security_id": event["security_id"], "effective_date": event["ex_date"],
                 "ratio_numerator": event["bonus_denominator"] + event["bonus_numerator"], "ratio_denominator": event["bonus_denominator"],
                 "terms_known_at_utc": event["terms_known_at_utc"]} for event in self.events.values()]
