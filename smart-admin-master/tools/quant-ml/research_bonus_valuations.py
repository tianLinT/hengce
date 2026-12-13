"""Explicit gross account marks for nontradable bonus rights. Never infer a share price."""

import re
from copy import deepcopy
from datetime import timedelta
from decimal import Decimal

from register_research_protocol import day, number, require
from research_labels import sourced
from research_source_audit import timestamp


FIELDS = {"mark_id", "event_id", "security_id", "date", "bonus_quantity", "gross_value_cny", "currency",
          "basis", "observed_at_utc", "known_at_utc", "source_reference", "source_document_sha256"}


class BonusValuationBook:
    def __init__(self, source, events, sessions):
        rows = sourced(source, "bonus_entitlement_marks")
        require(isinstance(rows, list) and len(rows) <= 20000, "送转权益估值清单无效或超过上限")
        self.marks, self.used, self.journal, identities = {}, set(), [], set()
        for original in rows:
            require(isinstance(original, dict) and set(original) == FIELDS, "送转权益估值字段不完整")
            row = deepcopy(original)
            identity, event_id = row["mark_id"], row["event_id"]
            require(isinstance(identity, str) and 0 < len(identity.strip()) <= 160 and identity not in identities,
                    "送转权益估值ID无效或重复")
            identities.add(identity)
            require(isinstance(event_id, str) and event_id in events, "送转权益估值事件越界")
            event = events[event_id]
            date = row["date"]
            require(date in sessions and event["ex_date"] <= date < event["credit_date"], "仅接受窗内除权后、到账前的当日权益估值")
            key = (event_id, date)
            require(key not in self.marks, "同一事件同日权益估值重复，不能挑选有利修订")
            require(type(row["security_id"]) is int and row["security_id"] == event["security_id"], "权益估值证券与事件不符")
            require(type(row["bonus_quantity"]) is int and 0 < row["bonus_quantity"] <= 10 ** 15, "权益估值股数须为有界正整数")
            require(row["currency"] == "CNY" and row["basis"] == "EXPLICIT_GROSS_ACCOUNT_ENTITLEMENT",
                    "只支持账户明确提供的人民币税前权益估值，不以原股价格或税后值替代")
            number(row["gross_value_cny"], "权益估值金额")
            amount = Decimal(str(row["gross_value_cny"]))
            require(amount <= Decimal("1e12") and amount == amount.quantize(Decimal(".01")), "权益估值须为有界、精确到分的账户金额")
            observed, known = timestamp(row["observed_at_utc"]), timestamp(row["known_at_utc"])
            require(observed == timestamp(date + "T07:00:00Z") and observed <= known
                    and (known + timedelta(hours=8)).date() == day(date), "权益估值须截至当日收盘且当个上海业务日可见，不回用晚到资料")
            require(isinstance(row["source_reference"], str) and 0 < len(row["source_reference"].strip()) <= 1000,
                    "权益估值缺原始来源引用")
            require(isinstance(row["source_document_sha256"], str)
                    and re.fullmatch(r"[0-9a-f]{64}", row["source_document_sha256"]) is not None, "权益估值原始凭据hash无效")
            self.marks[key] = row

    def take(self, event_id, date, quantity):
        key = (event_id, date)
        mark = self.marks.get(key)
        if mark is None:
            return None
        require(mark["bonus_quantity"] == quantity, "权益估值股数与实际待到账登记权益不一致")
        self.used.add(key)
        self.journal.append(dict(mark, source_authenticity="DECLARATIONS_ONLY", cash_usable=False, shares_tradable=False))
        return mark

    def finish(self):
        require(self.used == set(self.marks), "权益估值存在零登记或未使用记录，不能注入其他账户权益")
