#!/usr/bin/env python3
"""Prepare shared date indices from a sealed local inventory. No prices, no preregistration."""

import argparse
from bisect import bisect_left
from collections import Counter, defaultdict
from pathlib import Path

from export_research_inventory import write_inventory
from register_research_protocol import EVIDENCE_SCHEMA, checksum, day, read_json, require


def load_inventory(directory):
    directory = Path(directory)
    manifest = read_json(directory / "manifest.json")
    require(manifest.get("status") == "DRAFT_NOT_REGISTERED", "来源必须为只读清单草稿")
    files = manifest.get("files")
    required = {"baseline.json", "factor-config.json", "universe-draft.json", "calendar.json", "quote-date-index.json"}
    require(isinstance(files, dict) and required <= set(files), "来源清单缺少基线/当前因子配置/日期索引")
    documents = {}
    for name, digest in files.items():
        require(Path(name).name == name and name.endswith(".json"), "来源文件名不合法")
        require(checksum((directory / name).read_bytes()) == digest, "来源文件checksum不一致：" + name)
        documents[name] = read_json(directory / name)
    return documents, checksum((directory / "manifest.json").read_bytes())


def status_at(histories, observed):
    active = []
    for row in histories:
        start = row.get("effective_start_date")
        end = row.get("effective_end_date")
        if start is None:
            continue
        start = day(start)
        end = day(end) if end is not None else None
        require(end is None or start <= end, "状态有效期倒置")
        if start <= observed and (end is None or observed <= end):
            active.append(row)
    reliable = [row for row in active if row.get("reliable_flag") in (1, True)
                and row.get("status_source") and row["status_source"].strip()]
    if not reliable:
        return "UNRELIABLE_STATUS" if active else "MISSING_STATUS"
    if any(row.get("listed_flag") not in (0, 1) or row.get("st_flag") not in (0, 1) for row in reliable):
        return "INCOMPLETE_STATUS"
    states = {(row["listed_flag"], row["st_flag"]) for row in reliable}
    if len(states) != 1:
        return "CONFLICTING_STATUS"
    listed, st = next(iter(states))
    return "NOT_LISTED" if not listed else "ST" if st else "AVAILABLE"


def default_partitions(sessions):
    require(len(sessions) >= 120, "至少需要120个真实交易日才能准备分区草稿")
    first, second = len(sessions) * 3 // 5, len(sessions) * 4 // 5
    boundaries = ((0, first), (first, second), (second, len(sessions)))
    result = {}
    for name, (start, stop) in zip(("development", "calibration", "final_holdout"), boundaries):
        require(stop - start > 21, "分区不足21根日K")
        result[name] = {"start": sessions[start], "end": sessions[stop - 21], "label_end": sessions[stop - 1]}
    return result


def prepare(documents, source_hash, stride=21):
    require(type(stride) is int and 1 <= stride <= 63, "抽样间隔须为1～63个交易日")
    sessions = documents["calendar.json"]["sessions"]
    require(sessions and sessions == sorted(set(sessions)), "日历重复或倒序")
    for value in sessions:
        day(value)
    session_set = set(sessions)
    partitions = default_partitions(sessions)
    universe = documents["universe-draft.json"]
    securities = {row["security_id"]: row for row in universe["securities"]}
    require(len(securities) == len(universe["securities"]), "标的清单重复")
    dates = defaultdict(list)
    histories = defaultdict(list)
    for row in universe["status_history"]:
        require(row["security_id"] in securities, "状态历史不在冻结标的池")
        histories[row["security_id"]].append(row)
    index = documents["quote-date-index.json"]
    cutoff = index["data_cutoff"]
    day(cutoff)
    for row in index["rows"]:
        require(row["security_id"] in securities, "日K不在冻结标的池")
        day(row["trade_date"])
        require(row["trade_date"] in session_set and row["trade_date"] <= cutoff, "日K越过日历/截止日")
        dates[row["security_id"]].append(row["trade_date"])
    for values in dates.values():
        require(values == sorted(set(values)), "实际日K索引重复或倒序")
    selected_dates = sessions[::stride]  # Fixed global date grid, independent of returns and each stock's status.
    counts = Counter()
    rows = []
    for identity in sorted(securities):
        security = securities[identity]
        values = dates[identity]
        for observed in selected_dates:
            partition = next((name for name, window in partitions.items()
                              if window["start"] <= observed <= window["end"]), None)
            if partition is None:
                continue
            counts["planned"] += 1
            listed = security.get("listed_date")
            if listed is None or day(listed) > day(observed):
                counts["LISTING_DATE_UNKNOWN_OR_NOT_LISTED"] += 1
                continue
            state = status_at(histories[identity], day(observed))
            if state != "AVAILABLE":
                counts[state] += 1
                continue
            position = bisect_left(values, observed)
            if position >= len(values) or values[position] != observed:
                counts["OBSERVATION_BAR_MISSING"] += 1
                continue
            if position < 59:
                counts["INSUFFICIENT_INPUT_HISTORY"] += 1
                continue
            bars = values[position:position + 21]
            if len(bars) < 21:
                counts["INCOMPLETE_LABEL_DATES"] += 1
                continue
            if bars[-1] > partitions[partition]["label_end"]:
                counts["LABEL_CROSSES_PARTITION"] += 1
                continue
            rows.append({"security_id": identity, "observation_date": observed, "input_cutoff": observed,
                         "partition": partition, "bar_dates": bars, "entry_date": bars[1],
                         "label_dates": {str(horizon): bars[horizon] for horizon in (5, 10, 20)}})
            counts["included"] += 1
    per_partition = {name: sum(row["partition"] == name for row in rows) for name in partitions}
    common = {"schema_version": EVIDENCE_SCHEMA, "source": "FIXED_DATE_GRID_FROM_LOCAL_INVENTORY"}
    return {
        "observations-draft.json": dict(common, mode="HISTORICAL_COMPLETE_LABELS", data_cutoff=cutoff, rows=rows),
        "partitions-draft.json": {"status": "DRAFT_NOT_REGISTERED", "partitions": partitions,
                                   "final_holdout_unseen": False, "source_manifest_sha256": source_hash},
        "observation-audit.json": {"status": "DRAFT_NOT_REGISTERED", "source_manifest_sha256": source_hash,
                                   "stride_sessions": stride, "counts": dict(counts), "per_partition": per_partition,
                                   "point_in_time_status_evidence": "SOURCE_PUBLICATION_TIME_NOT_AUDITED",
                                   "independent_evaluation_ready": False,
                                   "baseline_config_comparison": documents["factor-config.json"]["version_comparison"],
                                   "blockers": ["日期分区仅为60/20/20草稿，未证明最终留出从未使用",
                                                "未审核退市边界及来源点时可见性",
                                                "未来缺失/跨界样本已单列，不得忽略其幸存者与覆盖偏差",
                                                "仅核对日期和观察日状态，尚未检查价格质量与实际可成交性",
                                                "基线完整评分配置/运行缓存/代码身份仍待核对"]},
    }


def main():
    parser = argparse.ArgumentParser(description="从只读清单生成共同观察草稿，不登记正式协议")
    parser.add_argument("--inventory", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--stride", type=int, default=21)
    args = parser.parse_args()
    try:
        documents, digest = load_inventory(args.inventory)
        result = prepare(documents, digest, args.stride)
        write_inventory(result, args.output)
        from register_research_protocol import canonical
        print(canonical(result["observation-audit.json"]))
    except (ValueError, KeyError, TypeError, OSError) as error:
        parser.exit(2, "共同观察草稿未生成：" + str(error) + "\n")


if __name__ == "__main__":
    main()
