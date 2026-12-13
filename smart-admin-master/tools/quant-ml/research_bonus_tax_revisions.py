"""Explicit assessment chains and cash refunds. No implied refunds or retrospective restatements."""

from copy import deepcopy
from decimal import Decimal

from register_research_protocol import number, require
from research_bonus_tax import BonusTaxLedger
from research_cash_flows import money
from research_deferred_dividend_tax import phase
from research_labels import sourced
from research_source_audit import timestamp


POLICY = "BONUS_TAX_REVISIONS_AND_EXPLICIT_REFUNDS"
REVISION_FIELDS = {"revision_id", "event_id", "sequence", "date", "previous_final_tax_cny", "revised_final_tax_cny",
                   "refund_entitlement_cny", "known_at_utc", "source_reference"}
REFUND_FIELDS = {"refund_id", "event_id", "revision_id", "date", "posted_at_utc", "known_at_utc", "amount_cny",
                 "currency", "debit_allocations", "source_reference"}


def amount(value, positive=False):
    number(value, "税务修订/退款金额", strictly_positive=positive)
    result = Decimal(str(value))
    require(result <= Decimal("1e12") and result == money(result), "税务修订/退款金额须有界且精确到分")
    return result


def identity(value):
    require(isinstance(value, str) and 0 < len(value.strip()) <= 160, "税务修订/退款身份无效")


class RevisedBonusTaxLedger(BonusTaxLedger):
    def __init__(self, source, events, assessments, receipts, sessions, calendar):
        super().__init__(source, events, assessments, receipts, sessions, calendar)
        require(source.get("bonus_tax_revisions_complete") is True and source.get("bonus_tax_refunds_complete") is True,
                "税务修订及实际退款清单完整性未知")
        revisions, refunds = sourced(source, "bonus_tax_revisions"), sourced(source, "bonus_tax_refunds")
        require(isinstance(revisions, list) and len(revisions) <= 1000 and isinstance(refunds, list) and len(refunds) <= 1000,
                "税务修订/退款清单格式或数量无效")
        self.revisions, self.refunds, self.revision_journal, self.refund_settlements = {}, [], [], []
        self.used_revisions, self.used_refunds, self.refunded_debits = set(), set(), {}
        chains = {}
        for original in revisions:
            require(isinstance(original, dict) and set(original) == REVISION_FIELDS, "税务修订字段不完整")
            row = deepcopy(original)
            key, event = row["revision_id"], row["event_id"]
            identity(key)
            require(key not in self.revisions and isinstance(event, str) and event in assessments, "税务修订重复或缺原始最终评估")
            require(type(row["sequence"]) is int and 1 <= row["sequence"] <= 1000, "税务修订序号无效")
            date, timing = phase(row["known_at_utc"])
            require(date == row["date"] and date in sessions
                    and timestamp(row["known_at_utc"]) > max(timestamp(assessments[event]["known_at_utc"]), timestamp(events[event]["recognition_at_utc"])),
                    "税务修订须在原始评估/权益确认之后的窗内盘前或收盘后可见")
            for field in ("previous_final_tax_cny", "revised_final_tax_cny", "refund_entitlement_cny"):
                amount(row[field])
            require(isinstance(row["source_reference"], str) and 0 < len(row["source_reference"].strip()) <= 1000, "税务修订缺账户来源")
            row["phase"] = timing
            self.revisions[key] = row
            chains.setdefault(event, []).append(row)
        for event, chain in chains.items():
            ordered = sorted(chain, key=lambda row: row["sequence"])
            require([row["sequence"] for row in ordered] == list(range(1, len(ordered) + 1)), "税务修订链序号缺口/重复")
            prior = assessments[event]
            previous = Decimal(str(prior["final_tax_cny"]))
            clock = max(prior["known_at_utc"], events[event]["recognition_at_utc"])
            for row in ordered:
                require(row["known_at_utc"] > clock and Decimal(str(row["previous_final_tax_cny"])) == previous,
                        "税务修订链时间倒退或前值不一致")
                previous, clock = Decimal(str(row["revised_final_tax_cny"])), row["known_at_utc"]
        ids = {row["debit_id"] for row in self.debits}
        for original in refunds:
            require(isinstance(original, dict) and set(original) == REFUND_FIELDS, "实际退税回执字段不完整")
            row = deepcopy(original)
            identity(row["refund_id"])
            require(row["refund_id"] not in ids, "实际退税回执重复或与扣税现金身份冲突")
            ids.add(row["refund_id"])
            require(isinstance(row["revision_id"], str) and row["revision_id"] in self.revisions, "退款缺对应税务修订")
            revision = self.revisions[row["revision_id"]]
            require(row["event_id"] == revision["event_id"] and row["currency"] == "CNY", "退款事件或币种不符")
            date, timing = phase(row["posted_at_utc"])
            require((date, timing) == phase(row["known_at_utc"]) and date == row["date"] and date in sessions
                    and timestamp(revision["known_at_utc"]) < timestamp(row["posted_at_utc"]) <= timestamp(row["known_at_utc"]),
                    "实际退款须晚于对应修订，且在窗内同日同阶段可见")
            total = amount(row["amount_cny"], True)
            require(isinstance(row["source_reference"], str) and 0 < len(row["source_reference"].strip()) <= 1000, "实际退款缺来源")
            allocations, seen, allocated = row["debit_allocations"], set(), Decimal(0)
            require(isinstance(allocations, list) and 0 < len(allocations) <= 1000, "退款须明确原实际扣款分配")
            for allocation in allocations:
                require(isinstance(allocation, dict) and set(allocation) == {"debit_id", "amount_cny"}, "退款扣款分配字段不符")
                identity(allocation["debit_id"])
                require(allocation["debit_id"] not in seen, "退款扣款分配重复")
                seen.add(allocation["debit_id"])
                allocated += amount(allocation["amount_cny"], True)
            require(allocated == total, "退款分配与实际到账金额不一致")
            self.refunds.append(dict(row, phase=timing))

    def accrue(self, event, quantity):
        super().accrue(event, quantity)
        self.accounts[event].update(refund_due=Decimal(0), refunded=Decimal(0), revision_id=None, revision_sequence=0)

    def scheduled(self, date, timing):
        result = super().scheduled(date, timing)
        result += [(row["known_at_utc"], "BONUS_TAX_REVISION", key, row) for key, row in self.revisions.items()
                   if (row["date"], row["phase"]) == (date, timing)]
        result += [(row["posted_at_utc"], "BONUS_TAX_REFUND", row["refund_id"], row) for row in self.refunds
                   if (row["date"], row["phase"]) == (date, timing)]
        return result

    def process(self, kind, row, cash, clock):
        if kind not in ("BONUS_TAX_REVISION", "BONUS_TAX_REFUND"):
            return super().process(kind, row, cash, clock)
        event = row["event_id"]
        require(event in self.accounts and event in self.applied, "税务修订/退款缺实际登记及已生效原始评估")
        account = self.accounts[event]
        require(timestamp(account["changed_at"]) <= timestamp(clock), "先前税务资料尚不可见，不能猜测修订/退款交错顺序")
        if kind == "BONUS_TAX_REVISION":
            key = row["revision_id"]
            require(key not in self.used_revisions and row["sequence"] == account["revision_sequence"] + 1
                    and Decimal(str(row["previous_final_tax_cny"])) == account["final"], "税务修订链重复/前值或序号不一致")
            value = Decimal(str(row["revised_final_tax_cny"]))
            due = Decimal(str(row["refund_entitlement_cny"]))
            require(due == max(account["paid"] - value, Decimal(0)), "账户明确退税权益与净已缴/修订税额不符，不能推造应收")
            account.update(final=value, refund_due=due, changed_at=clock, revision_id=key, revision_sequence=row["sequence"])
            self.used_revisions.add(key)
            self.revision_journal.append(dict(row, refund_receivable_after_cny=float(due),
                liability_after_cny=float(max(value - account["paid"], Decimal(0))), source_authenticity="DECLARATIONS_ONLY"))
            return cash
        require(row["refund_id"] not in self.used_refunds and row["revision_id"] == account["revision_id"],
                "退款重复或不属于当前生效的账户退税权益")
        value = Decimal(str(row["amount_cny"]))
        require(value <= account["refund_due"] and value <= account["paid"], "实际退款超过明确退税权益或净已缴税")
        debits = {entry["debit_id"]: entry for entry in self.debits}
        for allocation in row["debit_allocations"]:
            key = allocation["debit_id"]
            require(key in self.used and debits[key]["event_id"] == event, "退款分配缺同账户事件实际已扣款")
            used = self.refunded_debits.get(key, Decimal(0)) + Decimal(str(allocation["amount_cny"]))
            require(used <= Decimal(str(debits[key]["amount_cny"])), "同笔实际扣款被重复/超额退款")
        for allocation in row["debit_allocations"]:
            key = allocation["debit_id"]
            self.refunded_debits[key] = self.refunded_debits.get(key, Decimal(0)) + Decimal(str(allocation["amount_cny"]))
        cash = money(cash + value)
        account.update(paid=account["paid"] - value, refunded=account["refunded"] + value,
                       refund_due=account["refund_due"] - value, changed_at=row["known_at_utc"])
        self.used_refunds.add(row["refund_id"])
        self.refund_settlements.append(dict(row, signed_amount_cny=row["amount_cny"], cash_after_cny=float(cash)))
        return cash

    def liability(self):
        return None if self.current_unknown else sum((max(row["final"] - row["paid"], Decimal(0)) for row in self.accounts.values()), Decimal(0))

    def refund_receivable(self):
        return sum((row["refund_due"] for row in self.accounts.values()), Decimal(0))

    def finish(self):
        super().finish()
        require(self.used_revisions == set(self.revisions) and self.used_refunds == {row["refund_id"] for row in self.refunds},
                "税务修订或实际退款记录未完整处理")
