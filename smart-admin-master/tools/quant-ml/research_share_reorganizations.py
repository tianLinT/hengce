"""Exact integer split/consolidation receipts. No bonus allocation, rounding, or price adjustment."""

from datetime import timedelta

from register_research_protocol import day, number, require
from research_labels import sourced
from research_source_audit import timestamp


POLICY = "EXACT_INTEGER_SHARE_REORGANIZATION_RECEIPTS"
TYPES = ("SHARE_SPLIT", "SHARE_CONSOLIDATION")
EVENT_FIELDS = {"event_id", "type", "security_id", "record_date", "effective_date", "ratio_numerator",
                "ratio_denominator", "terms_known_at_utc", "source_reference"}
RECEIPT_FIELDS = {"receipt_id", "event_id", "credited_at_utc", "receipt_known_at_utc", "tradable_from_date", "lot_conversions",
                  "tax_effect_cny", "tax_known_at_utc", "cash_effect_cny", "source_reference"}


class ShareReorganizationBook:
    def __init__(self, actions, source, sessions, calendar, security_ids):
        require(isinstance(actions, list) and len(actions) <= 1000, "拆并事件数量无效")
        self.events, pairs, self.receipts, self.recorded, self.journal = {}, set(), {}, {}, []
        for event in actions:
            require(isinstance(event, dict) and set(event) == EVENT_FIELDS and event.get("type") in TYPES, "拆并事件字段/类型不完整")
            identity = event["event_id"]
            require(isinstance(identity, str) and 0 < len(identity.strip()) <= 160 and identity not in self.events, "拆并事件ID无效或重复")
            require(type(event["security_id"]) is int and event["security_id"] in security_ids, "拆并证券越界")
            record, effective = event["record_date"], event["effective_date"]
            require(record in sessions and effective in sessions and record < effective
                    and calendar.index(effective) == calendar.index(record) + 1, "本批须完整捕捉登记和下一交易日盘前拆并")
            pair = (event["security_id"], effective)
            require(pair not in pairs, "同一证券同日拆并重复")
            pairs.add(pair)
            numerator, denominator = event["ratio_numerator"], event["ratio_denominator"]
            require(all(type(value) is int and 1 <= value <= 10000 for value in (numerator, denominator))
                    and (numerator > denominator if event["type"] == "SHARE_SPLIT" else numerator < denominator), "新股数/旧股数比例与类型不一致")
            require(timestamp(event["terms_known_at_utc"]) <= timestamp(effective + "T01:00:00Z"), "拆并条款不能晚于生效日盘前才可见")
            require(isinstance(event["source_reference"], str) and event["source_reference"].strip(), "拆并条款缺来源")
            self.events[identity] = event
        receipts = sourced(source, "share_conversion_receipts")
        require(isinstance(receipts, list) and len(receipts) <= 1000, "拆并到账回执清单无效")
        receipt_ids = set()
        for receipt in receipts:
            require(isinstance(receipt, dict) and set(receipt) == RECEIPT_FIELDS and isinstance(receipt.get("event_id"), str)
                    and receipt["event_id"] in self.events and receipt["event_id"] not in self.receipts, "拆并回执重复/越界或字段缺失")
            identity = receipt["receipt_id"]
            require(isinstance(identity, str) and 0 < len(identity.strip()) <= 160 and identity not in receipt_ids, "拆并回执ID无效或重复")
            receipt_ids.add(identity)
            event = self.events[receipt["event_id"]]
            credited = timestamp(receipt["credited_at_utc"])
            require((credited + timedelta(hours=8)).date() == day(event["effective_date"])
                    and timestamp(event["record_date"] + "T07:00:00Z") < credited <= timestamp(event["effective_date"] + "T01:00:00Z")
                    and timestamp(event["terms_known_at_utc"]) <= credited, "仅支持有可见条款的生效日盘前实际到账")
            require(credited <= timestamp(receipt["receipt_known_at_utc"]) <= timestamp(event["effective_date"] + "T01:00:00Z"),
                    "股数和可卖信息的整份回执须在实际到账后、日初切片前可见")
            require(receipt["tradable_from_date"] in calendar and receipt["tradable_from_date"] >= event["effective_date"], "新增交易单位可卖日期须明确且不早于实际生效")
            for name in ("tax_effect_cny", "cash_effect_cny"):
                number(receipt[name], name)
                require(receipt[name] == 0, "本批只支持有明确零税/零现金影响证据的机械拆并，未知/非零不能忽略")
            require(timestamp(receipt["tax_known_at_utc"]) <= credited, "不能用未来税资料追认无税拆并")
            require(isinstance(receipt["source_reference"], str) and receipt["source_reference"].strip(), "拆并回执缺来源")
            changes = receipt["lot_conversions"]
            require(isinstance(changes, list) and 0 < len(changes) <= 20000, "拆并须有完整原买入批次转换")
            seen = set()
            for row in changes:
                require(isinstance(row, dict) and set(row) == {"buy_order_id", "before_quantity", "after_quantity"}
                        and isinstance(row["buy_order_id"], str) and row["buy_order_id"] not in seen, "拆并批次重复或格式无效")
                seen.add(row["buy_order_id"])
                require(all(type(row[key]) is int and 0 < row[key] <= 10 ** 15 for key in ("before_quantity", "after_quantity")), "拆并前后股数须为有界正整数")
            self.receipts[receipt["event_id"]] = receipt

    def record_close(self, date, lots):
        for identity, event in self.events.items():
            if event["record_date"] == date:
                self.recorded[identity] = {key: lot["remaining"] for key, lot in lots.items()
                                           if lot["security_id"] == event["security_id"] and lot["remaining"] > 0}

    def open_session(self, date, lots, orders):
        known_at = None
        for identity, event in self.events.items():
            if event["effective_date"] != date:
                continue
            recorded = self.recorded[identity]
            require((identity in self.receipts) == bool(recorded), "有登记权益必须有实际拆并回执；零权益不得注入他人股份")
            if not recorded:
                continue
            receipt = self.receipts[identity]
            actual = {key: lot["remaining"] for key, lot in lots.items() if lot["security_id"] == event["security_id"] and lot["remaining"] > 0}
            changes = {row["buy_order_id"]: row for row in receipt["lot_conversions"]}
            require(actual == recorded and set(changes) == set(recorded), "拆并回执须覆盖登记时全部实际余股，不能挪用/遗漏批次")
            total_after = 0
            for lot_id, quantity in recorded.items():
                row, lot = changes[lot_id], lots[lot_id]
                scaled = quantity * event["ratio_numerator"]
                require(scaled % event["ratio_denominator"] == 0, "逐批次有碎股，本批不舍入、不跨批次分摊或生成现金替代")
                expected = scaled // event["ratio_denominator"]
                require(row["before_quantity"] == quantity and row["after_quantity"] == expected, "实际股数与原余股/冻结比例不一致")
                require(receipt["tradable_from_date"] >= lot.get("sellable_from", lot["date"]), "不能用新拆并回执提前解除原批次不可卖限制")
                total_after += expected
            require(total_after <= 10 ** 15, "拆并后账户股数超过有界范围")
            for order in orders:
                require(timestamp(order.get("executed_at_utc")) >= max(timestamp(receipt["receipt_known_at_utc"]), timestamp(date + "T01:00:00Z")),
                        "生效日订单不能使用尚未到账或尚未过日初切片的拆并股份")
            for lot_id in recorded:
                lots[lot_id]["remaining"] = changes[lot_id]["after_quantity"]
                lots[lot_id]["sellable_from"] = receipt["tradable_from_date"]
            known_at = max(known_at or receipt["receipt_known_at_utc"], receipt["receipt_known_at_utc"])
            self.journal.append({"event_id": identity, "receipt_id": receipt["receipt_id"], "security_id": event["security_id"],
                                 "date": date, "credited_at_utc": receipt["credited_at_utc"], "receipt_known_at_utc": receipt["receipt_known_at_utc"],
                                 "tradable_from_date": receipt["tradable_from_date"],
                                 "total_before_quantity": sum(recorded.values()), "total_after_quantity": total_after,
                                 "lot_conversions": receipt["lot_conversions"], "source_authenticity": "DECLARATIONS_ONLY"})
        return known_at
