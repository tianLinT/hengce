"""Cash dividends: record-close entitlement, ex-date receivable, explicit after-close receipts."""

from decimal import Decimal
from datetime import timedelta

from register_research_protocol import day, number, require
from research_cash_flows import money
from research_labels import sourced
from research_source_audit import timestamp
from research_deferred_dividend_tax import DeferredTaxLedger


POLICY = "CASH_DIVIDEND_RECEIVABLES_EXPLICIT_FINAL_TAX"
EVENT_FIELDS = {"event_id", "type", "security_id", "record_date", "ex_date", "pay_date", "currency",
                "gross_cash_per_share_cny", "recognition_at_utc", "terms_known_at_utc", "source_reference"}
TAX_FIELDS = {"event_id", "eligible_quantity", "final_tax_cny", "known_at_utc", "source_reference"}
RECEIPT_FIELDS = {"receipt_id", "event_id", "date", "posted_at_utc", "gross_cny", "tax_withheld_cny", "net_cny", "source_reference"}


def amount(value, positive=False):
    number(value, "分红金额", strictly_positive=positive)
    result = Decimal(str(value))
    require(result == money(result), "账户分红及税款须精确到分")
    return result


class DividendBook:
    def __init__(self, actions, source, sessions, calendar, security_ids, deferred=False):
        require(isinstance(actions, list) and len(actions) <= 1000, "分红事件数量无效")
        self.events, pairs = {}, set()
        self.recorded, self.accrued, self.unknown_tax = {}, {}, {}
        self.accruals, self.settlements = [], []
        for event in actions:
            require(isinstance(event, dict) and set(event) == EVENT_FIELDS and event["type"] == "CASH_DIVIDEND"
                    and event["currency"] == "CNY", "仅支持完整人民币现金分红事件")
            identity = event["event_id"]
            require(isinstance(identity, str) and 0 < len(identity.strip()) <= 160 and identity not in self.events, "公司行为ID无效或重复")
            require(type(event["security_id"]) is int and event["security_id"] in security_ids, "分红事件标的越界")
            record, ex, pay = (event[key] for key in ("record_date", "ex_date", "pay_date"))
            require(record in sessions and ex in sessions and pay in calendar and record < ex <= pay
                    and calendar.index(ex) == calendar.index(record) + 1, "须在窗内完整捕捉登记与下一交易日除息，支付日须有冻结日历依据")
            pair = (event["security_id"], record, ex)
            require(pair not in pairs, "同一标的登记/除息事件重复，不能重复计息")
            pairs.add(pair)
            known, recognition = timestamp(event["terms_known_at_utc"]), timestamp(event["recognition_at_utc"])
            require(known <= recognition and timestamp(record + "T07:00:00Z") < recognition
                    and (recognition + timedelta(hours=8)).date() == day(ex)
                    and recognition <= timestamp(ex + "T01:00:00Z"), "分红条款须在除息日预注册的盘前确认时点可见")
            number(event["gross_cash_per_share_cny"], "每股税前红利", strictly_positive=True)
            require(Decimal(str(event["gross_cash_per_share_cny"])) <= Decimal("1000000"), "每股红利超出有界范围")
            require(isinstance(event["source_reference"], str) and event["source_reference"].strip(), "分红条款缺来源")
            self.events[identity] = event
        taxes, receipts = sourced(source, "dividend_tax_assessments"), sourced(source, "dividend_receipts")
        require(isinstance(taxes, list) and isinstance(receipts, list) and len(taxes) <= 1000 and len(receipts) <= 1000, "分红税款/到账清单无效")
        self.taxes, self.receipts, receipt_ids = {}, {}, set()
        for tax in taxes:
            require(isinstance(tax, dict) and set(tax) == TAX_FIELDS and isinstance(tax["event_id"], str)
                    and tax["event_id"] in self.events and tax["event_id"] not in self.taxes, "税款评估重复/越界或字段不完整")
            require(type(tax["eligible_quantity"]) is int and tax["eligible_quantity"] >= 0, "税款评估股数无效")
            amount(tax["final_tax_cny"])
            timestamp(tax["known_at_utc"])
            require(isinstance(tax["source_reference"], str) and tax["source_reference"].strip(), "税款缺账户专属来源")
            self.taxes[tax["event_id"]] = tax
        for receipt in receipts:
            require(isinstance(receipt, dict) and set(receipt) == RECEIPT_FIELDS and isinstance(receipt["event_id"], str)
                    and receipt["event_id"] in self.events and receipt["event_id"] not in self.receipts, "分红到账重复/越界或字段不完整")
            identity = receipt["receipt_id"]
            require(isinstance(identity, str) and identity.strip() and identity not in receipt_ids, "分红到账ID无效或重复")
            receipt_ids.add(identity)
            event = self.events[receipt["event_id"]]
            posted = timestamp(receipt["posted_at_utc"])
            require(receipt["date"] == event["pay_date"] and receipt["date"] in sessions
                    and posted > timestamp(receipt["date"] + "T07:00:00Z")
                    and (posted + timedelta(hours=8)).date() == day(receipt["date"]), "本批仅支持已约定支付日收盘后实际到账")
            gross, withheld, net = (amount(receipt[key]) for key in ("gross_cny", "tax_withheld_cny", "net_cny"))
            require(gross > 0 and withheld <= gross and net == gross - withheld, "分红到账税前/扣税/净额不一致")
            require(isinstance(receipt["source_reference"], str) and receipt["source_reference"].strip(), "分红到账缺来源")
            self.receipts[receipt["event_id"]] = receipt
        self.sessions = sessions
        self.deferred = DeferredTaxLedger(source, self.events, self.taxes, self.receipts, sessions, calendar) if deferred else None
        if self.deferred is not None:
            self.unknown_tax = self.deferred.current_unknown

    def open_session(self, date, orders):
        for identity, event in self.events.items():
            if event["ex_date"] != date:
                continue
            quantity = self.recorded[identity]
            tax = self.taxes.get(identity)
            if tax is not None:
                require(tax["eligible_quantity"] == quantity, "税款评估股数与真实登记日持仓不一致")
            if not quantity:
                require(tax is None or tax["final_tax_cny"] == 0, "零权益不能产生税款")
                continue
            for order in orders:
                require(timestamp(order.get("executed_at_utc")) >= timestamp(event["recognition_at_utc"]), "除息日订单不能早于盘前应收确认")
            gross = money(Decimal(str(event["gross_cash_per_share_cny"])) * quantity)
            require(gross > 0, "账户红利不足一分，本批不猜测碎分分配")
            known_tax = tax is not None and timestamp(tax["known_at_utc"]) <= timestamp(event["recognition_at_utc"])
            if tax is not None:
                require(Decimal(str(tax["final_tax_cny"])) <= gross, "税款超过该账户税前权益")
            reserved = Decimal(str(tax["final_tax_cny"])) if known_tax else None
            if self.deferred is not None:
                self.deferred.accrue(identity, quantity, gross)
            elif not known_tax:
                self.unknown_tax[identity] = "TAX_ASSESSMENT_MISSING" if tax is None else "LATE_TAX_ASSESSMENT_NOT_BACKFILLED"
            self.accrued[identity] = {"gross": gross, "tax": reserved}
            self.accruals.append({"event_id": identity, "date": date, "security_id": event["security_id"], "eligible_quantity": quantity,
                                  "gross_receivable_cny": float(gross), "known_final_tax_cny": float(reserved) if reserved is not None else None})

    def record_close(self, date, lots):
        for identity, event in self.events.items():
            if event["record_date"] == date:
                self.recorded[identity] = sum(lot["remaining"] for lot in lots.values() if lot["security_id"] == event["security_id"])

    def balances(self):
        gross = sum((row["gross"] for row in self.accrued.values()), Decimal(0))
        if self.deferred is not None:
            return gross, self.deferred.liability()
        tax = sum((row["tax"] for row in self.accrued.values() if row["tax"] is not None), Decimal(0))
        return gross, None if self.unknown_tax else tax

    def close_receipts(self, date):
        due = []
        for identity, event in self.events.items():
            if event["pay_date"] != date:
                continue
            entitled = self.recorded[identity] > 0
            require((identity in self.receipts) == entitled, "到期红利必须有完整到账；零权益不得注入他人红利")
            if entitled:
                receipt, balance = self.receipts[identity], self.accrued[identity]
                require(Decimal(str(receipt["gross_cny"])) == balance["gross"], "到账税前金额与登记日权益不一致")
                if self.deferred is None and balance["tax"] is not None:
                    require(Decimal(str(receipt["tax_withheld_cny"])) == balance["tax"], "已知最终税额须在该到账回执完整扣缴；延后/部分扣税尚不支持")
                due.append(receipt)
        return due

    def pay(self, receipt, cash):
        identity = receipt["event_id"]
        if self.deferred is not None:
            self.deferred.withhold(identity, Decimal(str(receipt["tax_withheld_cny"])), receipt["posted_at_utc"])
        cash = money(cash + Decimal(str(receipt["net_cny"])))
        self.accrued.pop(identity)
        self.settlements.append(dict(receipt, signed_amount_cny=receipt["net_cny"], cash_after_cny=float(cash)))
        return cash

    def balance_known_at(self):
        if self.deferred is not None:
            return max((row["changed_at"] for row in self.deferred.accounts.values()), default=None)
        return max((self.events[key]["recognition_at_utc"] for key in self.accrued), default=None)

    def cash_reserve(self):
        return self.deferred.cash_reserve(self.accrued) if self.deferred is not None else Decimal(0)
