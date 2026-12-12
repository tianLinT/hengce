#!/usr/bin/env python3
"""Seal external Kronos raw outputs for a local research viewer. Does not execute a model."""

import argparse
import re
from datetime import datetime, timedelta, timezone
from pathlib import Path

from register_research_protocol import canonical, checksum, read_json, require, text
from research_kronos_contract import validate_response

SCHEMA = "hengce.quant.kronos-snapshot.v1"


def snapshot(request, response, generated_at, source_reference):
    # The caller supplies the claimed generation time/source; this is not an attestation.
    text(source_reference, "外部来源引用")
    require(len(source_reference) <= 2000, "来源引用过长")
    require(isinstance(generated_at, str) and re.fullmatch(r"\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})", generated_at),
            "生成时间须为ISO8601且带时区")
    instant = datetime.fromisoformat(generated_at.replace("Z", "+00:00"))
    require(instant.tzinfo is not None and instant.utcoffset() is not None, "生成时间须带时区")
    require(instant <= datetime.now(timezone.utc) + timedelta(minutes=5), "生成时间不能在未来")
    require(instant.astimezone(timezone(timedelta(hours=8))).date().isoformat() >= request["data_cutoff"],
            "生成时间早于行情截止日")
    validate_response(request, response)
    request_json, response_json = canonical(request), canonical(response)
    payload = canonical({"request_json": request_json, "response_json": response_json,
                         "request_sha256": checksum(request_json.encode("utf-8")),
                         "response_sha256": checksum(response_json.encode("utf-8")),
                         "generated_at": generated_at, "source_reference": source_reference,
                         "model_training": "PRETRAINED", "source_status": "EXTERNAL_UNVERIFIED",
                         "validation_status": "STRUCTURAL_CHECK_ONLY", "research_only": True,
                         "formal_allowed": False, "buy_allowed": False,
                         "exporter_sha256": checksum(Path(__file__).read_bytes())})
    return {"schema_version": SCHEMA, "payload": payload, "payload_sha256": checksum(payload.encode("utf-8"))}


def export(request_path, response_path, output, generated_at, source_reference):
    for source in (request_path, response_path):
        require(Path(source).stat().st_size <= 4 * 1024 * 1024, "原始研究文件超过4MiB")
    envelope = snapshot(read_json(request_path), read_json(response_path), generated_at, source_reference)
    root = Path(output)
    root.mkdir(parents=True, exist_ok=True)
    target = root / (envelope["payload_sha256"] + ".json")
    if target.exists():
        require(read_json(target) == envelope, "同身份快照内容变化，拒绝覆盖")
        return target
    with target.open("x", encoding="utf-8") as stream:
        stream.write(canonical(envelope) + "\n")
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--request", required=True)
    parser.add_argument("--response", required=True)
    parser.add_argument("--generated-at", required=True, help="外部声称生成时间，ISO8601且带时区")
    parser.add_argument("--source-reference", required=True)
    parser.add_argument("--output", default="artifacts/quant-ml/kronos-snapshots")
    args = parser.parse_args()
    print(export(args.request, args.response, args.output, args.generated_at, args.source_reference))


if __name__ == "__main__":
    main()
