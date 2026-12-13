"""Account-declared final bonus tax and actual cash debits; never infer statutory rates."""

from copy import deepcopy
from decimal import Decimal

from register_research_protocol import number, require
from research_cash_flows import money
from research_deferred_dividend_tax import phase
from research_labels import sourced
from research_source_audit import timestamp


POLICY = "BONUS_GROSS_MARKS_DEFERRED_TAX_POINT_IN_TIME"
FIELDS = {"debit_id", "event_id", "date", "posted_at_utc", "known_at_utc", "amount_cny", "currency", "source_reference"}


class BonusTaxLedger:
    def __init__(self, source, events, assessments, receipts, sessions, calendar):
        require(source.get("bonus_tax_debits_complete") is True, "送转实际扣税清单完整性未知")
        rows = sourced(source, "bonus_tax_debits")
        require(isinstance(rows, list) and len(rows) <= 1000, "送转扣税清单格式或数量无效")
        self.events, self.assessments = events, assessments
        self.accounts, self.current_unknown, self.history, self.journal, self.settlements = {}, {}, [], [], []
        self.applied, self.used, self.debits = set(), set(), []
        identities = set()
        for identity, tax in assessments.items():
            if timestamp(tax["known_at_utc"]) > timestamp(events[identity]["recognition_at_utc"]):
                date, _ = phase(tax["known_at_utc"])
                require(date in calendar, "送转最终税资料日期须有冻结日历依据")
        for original in rows:
            require(isinstance(original, dict) and set(original) == FIELDS, "送转扣税回执字段不完整")
            row = deepcopy(original)
            identity, event = row["debit_id"], row["event_id"]
            require(isinstance(identity, str) and 0 < len(identity.strip()) <= 160 and identity not in identities, "送转扣税ID无效或重复")
            identities.add(identity)
            require(isinstance(event, str) and event in events and event in receipts, "送转扣税缺对应事件或实际股份到账回执")
            require(row["currency"] == "CNY" and row["date"] in sessions, "送转扣税币种或窗口日期无效")
            date, timing = phase(row["posted_at_utc"])
            known_date, known_phase = phase(row["known_at_utc"])
            require(date == known_date == row["date"] and timing == known_phase
                    and timestamp(receipts[event]["credited_at_utc"]) < timestamp(row["posted_at_utc"]) <= timestamp(row["known_at_utc"]),
                    "送转扣税须晚于实际股份到账，回执在同日同阶段可见，不能跨日/跨阶段追认现金")
            number(row["amount_cny"], "送转实际扣税", strictly_positive=True)
            value = Decimal(str(row["amount_cny"]))
            require(value <= Decimal("1e12") and value == money(value), "送转实际扣税须为有界、精确到分的金额")
            require(isinstance(row["source_reference"], str) and 0 < len(row["source_reference"].strip()) <= 1000, "送转扣税缺来源")
            self.debits.append(dict(row, phase=timing))

    def accrue(self, identity, quantity):
        clock = self.events[identity]["recognition_at_utc"]
        tax = self.assessments.get(identity)
        self.accounts[identity] = {"quantity": quantity, "paid": Decimal(0), "final": None, "changed_at": clock}
        if tax is not None and timestamp(tax["known_at_utc"]) <= timestamp(clock):
            self.assess(identity, clock)
        else:
            self.current_unknown[identity] = "FINAL_BONUS_TAX_NOT_YET_KNOWN"
            self.history.append({"event_id": identity, "from_utc": clock, "reason": self.current_unknown[identity]})

    def assess(self, identity, clock):
        account, tax = self.accounts[identity], self.assessments[identity]
        value = Decimal(str(tax["final_tax_cny"]))
        require(identity not in self.applied and tax["eligible_quantity"] == account["quantity"] and value >= account["paid"],
                "送转最终税评估重复、登记股数不符或小于已扣款；修订/退税本批不猜测")
        account.update(final=value, changed_at=clock)
        self.applied.add(identity)
        self.current_unknown.pop(identity, None)
        self.journal.append({"event_id": identity, "known_at_utc": tax["known_at_utc"], "effective_at_utc": clock,
                             "final_tax_cny": float(value), "already_paid_cny": float(account["paid"]),
                             "liability_after_cny": float(value - account["paid"]), "source_authenticity": "DECLARATIONS_ONLY"})

    def scheduled(self, date, timing):
        result = []
        for identity in self.accounts:
            if identity in self.applied or identity not in self.assessments:
                continue
            clock = max(self.assessments[identity]["known_at_utc"], self.events[identity]["recognition_at_utc"])
            if phase(clock) == (date, timing):
                result.append((clock, "BONUS_TAX_ASSESSMENT", identity, {"event_id": identity}))
        for row in self.debits:
            if (row["date"], row["phase"]) == (date, timing):
                result.append((row["posted_at_utc"], "BONUS_TAX_DEBIT", row["debit_id"], row))
        return result

    def process(self, kind, row, cash, clock):
        identity = row["event_id"]
        require(identity in self.accounts, "无实际登记权益，不能扣收他人送转税")
        require(timestamp(self.accounts[identity]["changed_at"]) <= timestamp(clock),
                "先前送转扣款资料尚不可见，不能提前使用已扣税额或猜测交错顺序")
        if kind == "BONUS_TAX_ASSESSMENT":
            self.assess(identity, clock)
            return cash
        require(kind == "BONUS_TAX_DEBIT" and row["debit_id"] not in self.used, "送转扣税类型无效或重复")
        account = self.accounts[identity]
        paid = account["paid"] + Decimal(str(row["amount_cny"]))
        require(paid <= Decimal("1e12") and (account["final"] is None or paid <= account["final"]), "送转累计扣税超过最终评估或有界范围")
        cash = money(cash - Decimal(str(row["amount_cny"])))
        require(cash >= 0, "送转扣税现金不足，不能借之后卖出或入金")
        account.update(paid=paid, changed_at=max(clock, row["known_at_utc"], account["changed_at"]))
        self.used.add(row["debit_id"])
        self.settlements.append(dict(row, signed_amount_cny=-row["amount_cny"], cash_after_cny=float(cash)))
        return cash

    def liability(self):
        return None if self.current_unknown else sum((row["final"] - row["paid"] for row in self.accounts.values()), Decimal(0))

    def cash_reserve(self):
        # Non-cash bonus rights cannot pay an outstanding tax bill.
        return self.liability()

    def known_at(self):
        return max((row["changed_at"] for row in self.accounts.values()), default=None)

    def finish(self):
        require(self.used == {row["debit_id"] for row in self.debits}, "送转实际扣税回执未完整入账")
