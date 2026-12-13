#!/usr/bin/env python3
"""Local receipt ledger and fixed-date diagnostics. Not trusted prediction registration."""

import argparse
import json
import re
from contextlib import contextmanager
from datetime import datetime, time, timedelta, timezone
from pathlib import Path

from export_kronos_snapshot import SCHEMA
from register_research_protocol import canonical, checksum, day, number, read_json, require, text, unique_object
from research_calibration import quantile
from research_kronos_contract import bar, validate_response

ZONE = timezone(timedelta(hours=8))
ZERO = "0" * 64
MAX_RECEIPTS = 1000


def _now():
    return datetime.now(timezone.utc)


def digest(value):
    return checksum(canonical(value).encode("utf-8"))


def instant(value):
    require(isinstance(value, str) and re.fullmatch(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})", value),
            "时间须为带时区的ISO8601")
    result = datetime.fromisoformat(value.replace("Z", "+00:00"))
    require(result.utcoffset() is not None, "时间缺少时区")
    return result.astimezone(timezone.utc)


def parse(value):
    require(isinstance(value, str) and len(value.encode("utf-8")) <= 8 * 1024 * 1024, "JSON字符串无效或过大")
    return json.loads(value, object_pairs_hook=unique_object,
                      parse_constant=lambda item: (_ for _ in ()).throw(ValueError("非有限JSON数字")))


def verify_snapshot(envelope):
    require(isinstance(envelope, dict) and envelope.get("schema_version") == SCHEMA, "快照版本错误")
    payload = envelope.get("payload")
    require(isinstance(payload, str) and checksum(payload.encode("utf-8")) == envelope.get("payload_sha256"), "快照checksum不一致")
    body = parse(payload)
    require(isinstance(body, dict), "快照正文必须为JSON对象")
    require(body.get("research_only") is True and body.get("formal_allowed") is False and body.get("buy_allowed") is False
            and body.get("source_status") == "EXTERNAL_UNVERIFIED" and body.get("validation_status") == "STRUCTURAL_CHECK_ONLY"
            and body.get("model_training") == "PRETRAINED", "快照研究/来源边界错误")
    text(body.get("source_reference"), "来源引用")
    require(len(body["source_reference"]) <= 2000 and re.fullmatch(r"[a-f0-9]{64}", body.get("exporter_sha256", "")), "来源/导出器身份无效")
    generated = instant(body.get("generated_at"))
    request, response = parse(body.get("request_json")), parse(body.get("response_json"))
    require(isinstance(request, dict) and isinstance(response, dict), "原始请求/响应必须为JSON对象")
    validated = validate_response(request, response)
    for key in ("request", "response"):
        require(checksum(body[key + "_json"].encode("utf-8")) == body.get(key + "_sha256") == validated[key + "_sha256"],
                "原始请求/响应checksum不一致")
    require(generated.astimezone(ZONE).date() >= day(request["data_cutoff"]), "生成声明早于输入截止日")
    return body, request, response


def safe_path(root, *parts):
    root = Path(root).resolve()
    target = root.joinpath(*parts)
    require(target.resolve().is_relative_to(root), "登记路径逃逸审计目录")
    return target


def read_bounded(path):
    require(Path(path).stat().st_size <= 8 * 1024 * 1024, "审计文件超过8MiB")
    return read_json(path)


@contextmanager
def writer(root):
    root = Path(root).resolve()
    root.mkdir(parents=True, exist_ok=True)
    lock = safe_path(root, ".write.lock")
    try:
        stream = lock.open("x", encoding="utf-8")
    except FileExistsError:
        raise ValueError("登记目录存在写入锁；请等待或人工核对中断，不自动清理锁")
    try:
        with stream:
            stream.write(_now().isoformat())
        yield root
    finally:
        lock.unlink()


def seal(path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists():
        require(read_bounded(path) == value, "已有审计文件损坏或内容变化，拒绝覆盖")
        return path
    with path.open("x", encoding="utf-8") as stream:
        stream.write(canonical(value) + "\n")
    return path


def audit(root):
    root = Path(root).resolve()
    receipts = safe_path(root, "receipts")
    files = sorted(receipts.glob("*.json")) if receipts.exists() else []
    require(len(files) <= MAX_RECEIPTS, "登记目录超过有界记录上限，请另行审计")
    records, previous, previous_time, request_first = [], ZERO, None, {}
    for sequence, file in enumerate(files, 1):
        require(file.name == f"{sequence:08d}.json", "接收记录序号缺失或文件名无效")
        envelope = read_bounded(safe_path(root, "receipts", file.name))
        require(isinstance(envelope, dict), "接收文件必须为JSON对象")
        body = envelope.get("record")
        require(isinstance(body, dict) and digest(body) == envelope.get("record_sha256"), "接收记录checksum不一致")
        require(body.get("schema_version") == "hengce.quant.kronos-local-receipt.v1"
                and type(body.get("sequence")) is int and body["sequence"] == sequence
                and body.get("previous_sha256") == previous, "接收链身份不一致")
        identity = body.get("snapshot_sha256")
        require(isinstance(identity, str) and re.fullmatch(r"[a-f0-9]{64}", identity), "快照身份无效")
        snapshot = read_bounded(safe_path(root, "snapshots", identity + ".json"))
        source, request, _ = verify_snapshot(snapshot)
        require(snapshot["payload_sha256"] == identity and body.get("request_sha256") == source["request_sha256"]
                and body.get("security_id") == request["security_id"] and body.get("data_cutoff") == request["data_cutoff"]
                and body.get("declared_generated_at") == source["generated_at"], "接收记录与原始快照不一致")
        received = instant(body.get("received_at"))
        require(previous_time is None or received >= previous_time, "接收时间倒退")
        deadline = datetime.combine(day(request["prediction_dates"][0]), time(9, 30), ZONE)
        timing = "LOCAL_RECEIPT_BEFORE_FIRST_SESSION" if received < deadline else "POSTHOC_LOCAL_RECEIPT"
        require(body.get("timing_status") == timing and body.get("first_session_open") == deadline.isoformat(), "接收时序标记错误")
        prior = request_first.get(source["request_sha256"])
        require(body.get("prior_same_request_sha256") == prior, "同请求重复采样记录断链")
        require(body.get("trust_status") == "LOCAL_UNATTESTED" and body.get("forward_evidence_allowed") is False
                and body.get("formal_allowed") is False and body.get("research_only") is True, "本地接收不得升级为真实前向证据")
        records.append(envelope)
        previous, previous_time = envelope["record_sha256"], received
        request_first.setdefault(source["request_sha256"], previous)
    return records


def register(root, snapshot_path):
    snapshot = read_bounded(snapshot_path)
    source, request, _ = verify_snapshot(snapshot)
    with writer(root) as directory:
        records = audit(directory)
        for item in records:
            if item["record"]["snapshot_sha256"] == snapshot["payload_sha256"]:
                return item
        require(len(records) < MAX_RECEIPTS, "登记目录已达1000条上限")
        received = _now()
        require(instant(source["generated_at"]) <= received + timedelta(minutes=5), "生成声明在未来，拒绝登记")
        if records:
            require(received >= instant(records[-1]["record"]["received_at"]), "本机时钟倒退，停止登记")
        deadline = datetime.combine(day(request["prediction_dates"][0]), time(9, 30), ZONE)
        prior = next((item["record_sha256"] for item in records if item["record"]["request_sha256"] == source["request_sha256"]), None)
        body = {"schema_version": "hengce.quant.kronos-local-receipt.v1", "sequence": len(records) + 1,
                "previous_sha256": records[-1]["record_sha256"] if records else ZERO,
                "snapshot_sha256": snapshot["payload_sha256"], "request_sha256": source["request_sha256"],
                "security_id": request["security_id"], "data_cutoff": request["data_cutoff"],
                "declared_generated_at": source["generated_at"], "received_at": received.isoformat(),
                "first_session_open": deadline.isoformat(), "prior_same_request_sha256": prior,
                "timing_status": "LOCAL_RECEIPT_BEFORE_FIRST_SESSION" if received < deadline else "POSTHOC_LOCAL_RECEIPT",
                "trust_status": "LOCAL_UNATTESTED", "forward_evidence_allowed": False,
                "research_only": True, "formal_allowed": False}
        envelope = {"record": body, "record_sha256": digest(body)}
        seal(safe_path(directory, "snapshots", snapshot["payload_sha256"] + ".json"), snapshot)
        seal(safe_path(directory, "receipts", f"{len(records) + 1:08d}.json"), envelope)
        return envelope


def history(root, security_id=None, before_sequence=None, limit=20):
    require(type(limit) is int and 1 <= limit <= 100, "查询条数须为1～100")
    require(security_id is None or type(security_id) is int and security_id > 0, "标的ID无效")
    require(before_sequence is None or type(before_sequence) is int and before_sequence > 0, "分页游标无效")
    records = audit(root)
    filtered = [item for item in reversed(records) if (security_id is None or item["record"]["security_id"] == security_id)
                and (before_sequence is None or item["record"]["sequence"] < before_sequence)]
    selected = filtered[:limit]
    return {"records": selected, "total_receipts": len(records), "matched": len(filtered),
            "next_before_sequence": selected[-1]["record"]["sequence"] if len(filtered) > limit else None,
            "trust_status": "LOCAL_UNATTESTED", "research_only": True, "formal_allowed": False}


def evaluate_actuals(request, response, actuals, receipt):
    validate_response(request, response)
    require(isinstance(actuals, dict) and len(canonical(actuals).encode("utf-8")) <= 1024 * 1024, "实际行情须为1MiB以内的JSON对象")
    require(actuals.get("schema_version") == "hengce.quant.kronos-actuals.v1"
            and actuals.get("security_id") == request["security_id"] and type(actuals.get("security_id")) is int,
            "实际行情标的/协议不一致")
    require(actuals.get("adjust_type") == "forward" and actuals.get("volume_unit") == "SHARES" and actuals.get("amount_unit") == "CNY"
            and actuals.get("input_bars_sha256") == digest(request["bars"]), "实际行情未绑定同一输入/复权/单位")
    require(actuals.get("calendar_sha256") == digest(request["calendar_sessions"]), "实际行情日历身份不一致")
    text(actuals.get("source_reference"), "实际行情来源")
    cutoff = day(actuals.get("completed_through"))
    now = _now().astimezone(ZONE)
    require(cutoff <= now.date() and (cutoff < now.date() or now.time() >= time(15)), "实际行情截止尚未收盘")
    completed_day = now.date() if now.time() >= time(15) else now.date() - timedelta(days=1)
    rows = actuals.get("bars")
    require(isinstance(rows, list) and 1 <= len(rows) <= 21 and digest(rows) == actuals.get("bars_sha256"), "实际行情条数/checksum无效")
    for row in rows:
        bar(row)
    dates = [row["date"] for row in rows]
    allowed = {request["data_cutoff"], *request["prediction_dates"]}
    require(dates == sorted(set(dates)) and set(dates) <= allowed and max(dates) <= cutoff.isoformat(), "实际行情日期重复/越界/晚于完成截止")
    by_date = {row["date"]: row for row in rows}
    require(by_date.get(request["data_cutoff"]) == request["bars"][-1], "实际行情锚点被修订，不能混用复权口径")
    results, anchor = [], request["bars"][-1]["close"]
    for horizon in (5, 10, 20):
        expected = request["prediction_dates"][:horizon]
        missing = [value for value in expected if value <= cutoff.isoformat() and value not in by_date]
        result = {"horizon": horizon, "label_date": expected[-1], "expected_bars": horizon,
                  "observed_bars": sum(value in by_date for value in expected), "missing_completed_dates": missing,
                  "calendar_mature": day(expected[-1]) <= completed_day,
                  "unavailable_mature_dates": [value for value in expected if day(value) <= completed_day and value not in by_date],
                  "status": "WAITING_CALENDAR_MATURITY" if day(expected[-1]) > completed_day else "WAITING_ACTUAL_DATA",
                  "actual_return_pct": None, "median_error_pp": None,
                  "flat_baseline_error_pp": None, "direction_match": None, "p05_p95_contains_actual": None}
        if expected[-1] <= cutoff.isoformat():
            if missing:
                result["status"] = "MISSING_ACTUAL_BARS"
            else:
                price = by_date[expected[-1]]["close"]
                predicted = [path[horizon - 1]["close"] for path in response["paths"]]
                median = quantile(predicted, .5)
                actual_return = (price - anchor) / anchor * 100
                predicted_return = (median - anchor) / anchor * 100
                number(actual_return, "实际方向收益", minimum=-100)
                number(abs(predicted_return), "预测方向收益")
                error = abs(predicted_return - actual_return)
                number(error, "预测误差")
                result.update(status="MATURE_DESCRIPTIVE_ONLY", actual_return_pct=actual_return,
                              median_error_pp=error, flat_baseline_error_pp=abs(actual_return),
                              direction_match=(predicted_return > 0) == (actual_return > 0) if predicted_return != 0 and actual_return != 0 else None,
                              p05_p95_contains_actual=quantile(predicted, .05) <= price <= quantile(predicted, .95))
        results.append(result)
    return {"horizons": results, "completed_through": cutoff.isoformat(), "as_of_completed_local_day": completed_day.isoformat(),
            "receipt_timing_status": receipt["timing_status"],
            "trust_status": "LOCAL_UNATTESTED", "actual_source_status": "EXTERNAL_UNVERIFIED",
            "research_only": True, "forward_evidence_allowed": False, "formal_allowed": False, "buy_allowed": False,
            "note": "按冻结预测日期诊断，缺日K不顺延。方向平局不记命中；分位覆盖不是校准胜率。未计成交/成本，不能证明选股价值或充当原系统前向证据。"}


def evaluate(root, sequence, actuals_path):
    require(type(sequence) is int and sequence > 0, "接收序号无效")
    actuals = read_bounded(actuals_path)
    with writer(root) as directory:
        records = audit(directory)
        require(sequence <= len(records), "接收序号不存在")
        require(not records or _now() >= instant(records[-1]["record"]["received_at"]), "本机时钟早于最后接收时间，停止评价")
        receipt = records[sequence - 1]
        source = read_bounded(safe_path(directory, "snapshots", receipt["record"]["snapshot_sha256"] + ".json"))
        _, request, response = verify_snapshot(source)
        result = evaluate_actuals(request, response, actuals, receipt["record"])
        inputs = {"receipt_sha256": receipt["record_sha256"], "snapshot_sha256": source["payload_sha256"],
                  "request_sha256": receipt["record"]["request_sha256"], "actuals_sha256": digest(actuals),
                  "as_of_completed_local_day": result["as_of_completed_local_day"],
                  "implementation": {path: checksum(Path(__file__).with_name(path).read_bytes()) for path in
                                     ("research_kronos_history.py", "research_kronos_contract.py", "research_calibration.py", "register_research_protocol.py")}}
        body = {"schema_version": "hengce.quant.kronos-local-evaluation.v2", "inputs": inputs,
                "receipt_json": canonical(receipt), "actuals_json": canonical(actuals),
                "actual_bars_json": canonical(actuals["bars"]), "result": result}
        target = safe_path(directory, "evaluations", digest(inputs) + ".json")
        seal(target, {"payload": canonical(body), "payload_sha256": digest(body)})
        return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("operation", choices=["register", "list", "evaluate"])
    parser.add_argument("--root", default="artifacts/quant-ml/kronos-local-history")
    parser.add_argument("--snapshot")
    parser.add_argument("--security-id", type=int)
    parser.add_argument("--before-sequence", type=int)
    parser.add_argument("--limit", type=int, default=20)
    parser.add_argument("--sequence", type=int)
    parser.add_argument("--actuals")
    args = parser.parse_args()
    if args.operation == "register":
        require(bool(args.snapshot), "登记必须提供--snapshot")
        result = register(args.root, args.snapshot)
    elif args.operation == "list":
        result = history(args.root, args.security_id, args.before_sequence, args.limit)
    else:
        require(bool(args.actuals), "评价必须提供--actuals")
        result = {"path": str(evaluate(args.root, args.sequence, args.actuals))}
    print(canonical(result))


if __name__ == "__main__":
    main()
