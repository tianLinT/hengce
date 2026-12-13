"""Explicit final assessments and actual debits. No tax-rate or holding-period inference."""

from datetime import timedelta
from decimal import Decimal

from register_research_protocol import day, number, require
from research_cash_flows import money
from research_labels import sourced
from research_source_audit import timestamp


POLICY = "CASH_DIVIDEND_DEFERRED_TAX_POINT_IN_TIME"
DEBIT_FIELDS = {"debit_id", "event_id", "date", "posted_at_utc", "amount_cny", "currency", "source_reference"}


def phase(clock):
    instant = timestamp(clock)
    date = (instant + timedelta(hours=8)).date().isoformat()
    if instant <= timestamp(date + "T01:00:00Z"):
        return date, "PREOPEN"
    require(instant > timestamp(date + "T07:00:00Z"), "递延税资料/扣款本批仅支持盘前或收盘后，不推算盘中顺序")
    return date, "AFTER_CLOSE"


class DeferredTaxLedger:
    def __init__(self, source, events, assessments, receipts, sessions, calendar):
        require(source.get("dividend_tax_debits_complete") is True, "递延税实际扣款清单完整性未知")
        rows = sourced(source, "dividend_tax_debits")
        require(isinstance(rows, list) and len(rows) <= 1000, "递延税扣款清单超范围或格式无效")
        self.events, self.assessments = events, assessments
        self.accounts, self.current_unknown, self.history, self.journal, self.settlements = {}, {}, [], [], []
        self.applied, self.used_debits, self.debits = set(), set(), []
        identities = set()
        for identity, tax in assessments.items():
            if timestamp(tax["known_at_utc"]) > timestamp(events[identity]["recognition_at_utc"]):
                known_date, _ = phase(tax["known_at_utc"])
                require(known_date in calendar, "递延最终税资料日期须有冻结日历依据")
        for row in rows:
            require(isinstance(row, dict) and set(row) == DEBIT_FIELDS, "递延税扣款字段不完整")
            identity = row["debit_id"]
            require(isinstance(identity, str) and 0 < len(identity.strip()) <= 160 and identity not in identities, "递延税扣款ID无效或重复")
            identities.add(identity)
            event_id = row["event_id"]
            require(isinstance(event_id, str) and event_id in events and event_id in receipts, "扣款缺对应分红事件或真实到账回执")
            require(row["currency"] == "CNY" and row["date"] in sessions, "递延税币种/窗口日期不支持")
            posted_date, timing = phase(row["posted_at_utc"])
            require(posted_date == row["date"] and timestamp(row["posted_at_utc"]) > timestamp(receipts[event_id]["posted_at_utc"]),
                    "递延扣款须晚于对应实际红利到账且日期一致")
            number(row["amount_cny"], "递延税实际扣款", strictly_positive=True)
            value = Decimal(str(row["amount_cny"]))
            require(value == money(value), "实际扣款须精确到分")
            require(isinstance(row["source_reference"], str) and row["source_reference"].strip(), "实际税款缺来源")
            self.debits.append(dict(row, phase=timing))

    def accrue(self, identity, quantity, gross):
        event, tax = self.events[identity], self.assessments.get(identity)
        clock = event["recognition_at_utc"]
        self.accounts[identity] = {"gross": gross, "paid": Decimal(0), "final": None, "changed_at": clock, "dividend_paid": False}
        if tax is not None and timestamp(tax["known_at_utc"]) <= timestamp(clock):
            self.apply_assessment(identity, clock)
        else:
            reason = "TAX_ASSESSMENT_MISSING" if tax is None else "TAX_NOT_YET_KNOWN"
            self.current_unknown[identity] = reason
            self.history.append({"event_id": identity, "from_utc": clock, "reason": reason})

    def apply_assessment(self, identity, effective_at):
        account, tax = self.accounts[identity], self.assessments[identity]
        value = Decimal(str(tax["final_tax_cny"]))
        require(account["paid"] <= value <= account["gross"], "最终税款小于已扣款或大于税前权益；退税/更正尚不支持")
        account.update(final=value, changed_at=effective_at)
        self.applied.add(identity)
        self.current_unknown.pop(identity, None)
        self.journal.append({"event_id": identity, "known_at_utc": tax["known_at_utc"], "effective_at_utc": effective_at,
                             "final_tax_cny": float(value), "already_paid_cny": float(account["paid"]),
                             "liability_after_cny": float(value - account["paid"])})

    def scheduled(self, date, timing):
        events = []
        for identity in self.accounts:
            if identity in self.applied or identity not in self.assessments:
                continue
            effective = max(self.assessments[identity]["known_at_utc"], self.events[identity]["recognition_at_utc"])
            event_date, event_phase = phase(effective)
            if event_date == date and event_phase == timing:
                events.append((effective, "TAX_ASSESSMENT", identity, {"event_id": identity}))
        for row in self.debits:
            if row["date"] == date and row["phase"] == timing:
                events.append((row["posted_at_utc"], "TAX_DEBIT", row["debit_id"], row))
        return events

    def process(self, kind, row, cash, clock):
        identity = row["event_id"]
        require(identity in self.accounts, "无实际登记权益，不能扣收他人红利税")
        if kind == "TAX_ASSESSMENT":
            self.apply_assessment(identity, clock)
            return cash
        require(row["debit_id"] not in self.used_debits and self.accounts[identity]["dividend_paid"], "扣款重复或早于实际分红到账")
        account = self.accounts[identity]
        paid = account["paid"] + Decimal(str(row["amount_cny"]))
        require(paid <= account["gross"] and (account["final"] is None or paid <= account["final"]), "扣税累计超过权益/明确最终税款，不能重复扣税")
        cash = money(cash - Decimal(str(row["amount_cny"])))
        require(cash >= 0, "递延税扣款现金不足，不能借之后卖出/入金或红利")
        account.update(paid=paid, changed_at=clock)
        self.used_debits.add(row["debit_id"])
        self.settlements.append(dict(row, signed_amount_cny=-row["amount_cny"], cash_after_cny=float(cash)))
        return cash

    def withhold(self, identity, withheld, clock):
        account = self.accounts[identity]
        paid = account["paid"] + withheld
        require(paid <= account["gross"] and (account["final"] is None or paid <= account["final"]), "红利预扣超过权益/明确最终税款")
        account.update(paid=paid, dividend_paid=True, changed_at=clock)

    def liability(self):
        return None if self.current_unknown else sum((row["final"] - row["paid"] for row in self.accounts.values()), Decimal(0))

    def cash_reserve(self, accrued):
        if self.current_unknown:
            return None
        return sum((max(row["final"] - row["paid"] - accrued.get(identity, {}).get("gross", Decimal(0)), Decimal(0))
                    for identity, row in self.accounts.items()), Decimal(0))
