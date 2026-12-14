#!/usr/bin/env python3
"""Freeze an E0 research protocol before evaluation. Standard library only; no DB access."""

import argparse
import hashlib
import json
import math
import re
from datetime import date, datetime, timezone
from pathlib import Path

SCHEMA = "hengce.quant.incremental-research.v3"
EVIDENCE_KEYS = ("baseline", "variants", "universe", "observations", "calendar", "execution")
EVIDENCE_SCHEMA = "hengce.quant.research-evidence.v1"


def canonical(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"), allow_nan=False)


def checksum(data):
    return hashlib.sha256(data).hexdigest()


def require(condition, message):
    if not condition:
        raise ValueError(message)


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        require(key not in result, "重复JSON字段：" + key)
        result[key] = value
    return result


def read_json(path):
    return json.loads(Path(path).read_text(encoding="utf-8-sig"), object_pairs_hook=unique_object,
                      parse_constant=lambda value: (_ for _ in ()).throw(ValueError("非有限JSON数字")))


def text(value, name):
    require(isinstance(value, str) and bool(value.strip()), name + "必须填写")


def number(value, name, minimum=0, strictly_positive=False):
    require(type(value) in (int, float) and math.isfinite(value), name + "必须为有限数字")
    require(value > minimum if strictly_positive else value >= minimum, name + "超出范围")


def day(value):
    require(isinstance(value, str) and re.fullmatch(r"\d{4}-\d{2}-\d{2}", value), "日期必须为YYYY-MM-DD")
    return date.fromisoformat(value)


def validate(spec):
    require(isinstance(spec, dict) and spec.get("schema_version") == SCHEMA, "协议版本不支持")
    require(spec.get("research_only") is True, "协议仅允许研究用途")
    require(spec.get("final_holdout_unseen") is True, "最终留出已查看或未声明；须另选未使用留出区")
    for key in ("name", "owner", "baseline_version", "success_definition", "tie_policy",
                "unresolved_policy", "missing_data_policy", "benchmark_definition",
                "signal_deduplication", "pretraining_overlap_policy", "stopping_rule"):
        text(spec.get(key), key)
    require(spec.get("arms") == ["A_BASELINE", "B_CALIBRATION_EV", "C_KRONOS", "D_COMBINED"],
            "必须固定A/B/C/D四组，不能只选择最佳方案")
    require(spec.get("horizons") == [5, 10, 20], "必须分开评价T+5/T+10/T+20")
    require(spec.get("primary_metric") == "COST_ADJUSTED_INDUSTRY_EXCESS", "主指标必须为成本后行业超额")
    require(spec.get("entry_policy") == "NEXT_EXECUTABLE_BAR", "必须从下一根真实可执行K线评价")
    require(spec.get("split_policy") == "CHRONOLOGICAL_WITH_LABEL_PURGE", "禁止随机划分时间样本")
    require(spec.get("decision_if_inconclusive") == "NOT_ADOPTED", "不确定结果不得正式接入")
    for key in ("min_excess_improvement_pp", "max_drawdown_worsening_pp", "max_tail_loss_worsening_pp",
                "max_turnover_increase_pp", "max_coverage_drop_pp", "min_brier_improvement"):
        number(spec.get(key), key, strictly_positive=key.startswith("min_"))
    for key in ("round_trip_cost_pct", "slippage_pct"):
        number(spec.get(key), key)
    for key, minimum in (("min_events_per_arm", 20), ("min_securities_per_arm", 10),
                         ("min_rolling_windows", 3), ("max_attempts", 1)):
        require(type(spec.get(key)) is int and spec[key] >= minimum, key + "不足")
    require(spec["min_events_per_arm"] >= spec["min_securities_per_arm"], "事件数不能少于独立标的数")
    require(spec.get("uncertainty_method") == "PAIRED_SECURITY_MONTH_BLOCK", "必须预注册配对标的/月份分块诊断")
    require(spec.get("non_execution_policy") == "REPORT_UNFILLED_AND_CASH", "不可成交必须报告未成交及空仓")
    windows = spec.get("partitions")
    require(isinstance(windows, dict) and set(windows) == {"development", "calibration", "final_holdout"},
            "必须分开开发、校准、最终留出")
    previous_label_end = None
    for key in ("development", "calibration", "final_holdout"):
        window = windows[key]
        require(isinstance(window, dict), "日期分区格式错误")
        start, end, label_end = (day(window.get(field)) for field in ("start", "end", "label_end"))
        require(start <= end <= label_end, key + "日期倒置或标签截止早于观察截止")
        require(previous_label_end is None or previous_label_end < start, key + "与前一区标签重叠")
        previous_label_end = label_end
    evidence = spec.get("evidence")
    require(isinstance(evidence, dict) and set(evidence) == set(EVIDENCE_KEYS), "缺少基线/方案/标的池/观察日/日历/成交约束证据")
    for key in EVIDENCE_KEYS:
        item = evidence[key]
        require(isinstance(item, dict), "证据格式错误：" + key)
        text(item.get("path"), key + ".path")
        require(isinstance(item.get("sha256"), str) and re.fullmatch(r"[a-f0-9]{64}", item["sha256"]),
                "证据指纹缺失：" + key)


def load_evidence(spec, base, with_joint_plan=False):
    files = {}
    for key in EVIDENCE_KEYS:
        entry = spec["evidence"][key]
        data = (base / entry["path"]).read_bytes()
        require(checksum(data) == entry["sha256"], "证据checksum不一致：" + key)
        files[key] = data
    joint_plan = validate_evidence(spec, files)
    return (files, joint_plan) if with_joint_plan else files


def validate_evidence(spec, files):
    """Check declared evidence semantics, not the authenticity of the upstream source."""
    documents = {}
    for key, data in files.items():
        item = json.loads(data.decode("utf-8-sig"), object_pairs_hook=unique_object)
        require(isinstance(item, dict) and item.get("schema_version") == EVIDENCE_SCHEMA,
                "证据结构版本不支持：" + key)
        text(item.get("source"), key + ".source")
        documents[key] = item

    baseline = documents["baseline"]
    require(baseline.get("scope") != "STRATEGY_VERSION_ROW_ONLY_REQUIRES_SCORING_CONFIG_AUDIT",
            "基线仍是未完成评分配置审核的导出草稿")
    require(baseline.get("version") == spec["baseline_version"], "基线版本与协议不一致")
    require(isinstance(baseline.get("parameters"), dict) and bool(baseline["parameters"]), "基线参数快照缺失")
    variants = documents["variants"].get("arms")
    require(isinstance(variants, dict) and set(variants) == set(spec["arms"]), "四组方案证据不完整")
    for arm, variant in variants.items():
        require(isinstance(variant, dict), "方案结构错误")
        require(variant.get("baseline_sha256") == spec["evidence"]["baseline"]["sha256"], "方案未绑定共同基线")
        for shared in ("observations", "execution"):
            require(variant.get(shared + "_sha256") == spec["evidence"][shared]["sha256"],
                    "方案未绑定共同证据：" + shared)
        text(variant.get("method"), arm + ".method")
        require(isinstance(variant.get("parameters"), dict) and bool(variant["parameters"]), "方案参数缺失")
        require(variant.get("status") in ("SPECIFIED", "ENVIRONMENT_BLOCKED"), "预注册方案不能冒充验证通过")
    require(variants["A_BASELINE"]["method"] == "BASELINE"
            and variants["A_BASELINE"]["parameters"] == baseline["parameters"], "A组未使用原始基线参数")
    methods = {"B_CALIBRATION_EV": "CALIBRATION_EV", "C_KRONOS": "KRONOS", "D_COMBINED": "CALIBRATION_EV_KRONOS"}
    for arm, method in methods.items():
        require(variants[arm]["method"] == method, "方案方法身份不匹配：" + arm)
    calibration = variants["B_CALIBRATION_EV"]["parameters"].get("calibration_ev")
    kronos = variants["C_KRONOS"]["parameters"].get("kronos")
    require(isinstance(calibration, dict) and bool(calibration), "B组缺少校准/期望收益方法参数")
    require(isinstance(kronos, dict) and bool(kronos), "C组缺少Kronos研究方法参数")
    require(set(variants["B_CALIBRATION_EV"]["parameters"]) == {"calibration_ev"}
            and set(variants["C_KRONOS"]["parameters"]) == {"kronos"}, "单项组包含未登记组合参数")
    require(variants["D_COMBINED"]["parameters"] == {"calibration_ev": calibration, "kronos": kronos},
            "D组未使用与B/C相同的冻结单项参数")

    calendar = documents["calendar"].get("sessions")
    require(isinstance(calendar, list) and bool(calendar), "交易日历为空")
    sessions = [day(value) for value in calendar]
    require(sessions == sorted(set(sessions)), "交易日历必须严格递增且不重复")
    session_set = set(sessions)

    universe = documents["universe"]
    require(universe.get("delisting_dates_reviewed") is not False, "历史退市日期仍待审核")
    require(universe.get("population_policy") == "HISTORICAL_INCLUDING_DELISTED", "必须声明历史含退市标的池")
    securities = universe.get("securities")
    require(isinstance(securities, list) and bool(securities), "历史标的清单为空")
    securities_by_id = {}
    for security in securities:
        require(isinstance(security, dict), "标的记录格式错误")
        identity = security.get("security_id")
        require(type(identity) is int and identity > 0 and identity not in securities_by_id, "标的ID无效或重复")
        listed = day(security.get("listed_date"))
        delisted = day(security["delisted_date"]) if security.get("delisted_date") is not None else None
        require(delisted is None or listed <= delisted, "上市退市日期倒置")
        securities_by_id[identity] = (listed, delisted)
    status_evidence = universe.get("status_evidence")
    require(isinstance(status_evidence, list) and bool(status_evidence), "缺少状态公告时间证据，可靠标记不能替代点时证据")
    for status in status_evidence:
        require(isinstance(status, dict) and type(status.get("security_id")) is int
                and status["security_id"] in securities_by_id, "状态来源标的不在冻结标的池")
        require(status.get("reliable") is True, "状态来源未确认可靠")
        day(status.get("source_published_date"))
        start = day(status.get("effective_start_date"))
        end = day(status["effective_end_date"]) if status.get("effective_end_date") is not None else None
        require(end is None or start <= end, "状态来源有效期倒置")
        text(status.get("source_reference"), "状态来源引用")
        require(isinstance(status.get("source_sha256"), str)
                and re.fullmatch(r"[a-f0-9]{64}", status["source_sha256"]), "状态来源原文指纹缺失")
        require(type(status.get("listed")) is bool and type(status.get("st")) is bool, "状态来源标记缺失")

    execution = documents["execution"]
    for key in ("entry_policy", "non_execution_policy", "round_trip_cost_pct", "slippage_pct"):
        if key.endswith("pct"):
            number(execution.get(key), "execution." + key)
        require(execution.get(key) == spec[key], "成交证据与协议不一致：" + key)
    require(execution.get("label_policy") == "NTH_HOLDING_BAR_CLOSE_FROM_ENTRY_OPEN", "标签必须固定进入后第N根日K收盘")
    require(isinstance(execution.get("constraints"), dict) and bool(execution["constraints"]), "共同成交与风险约束缺失")
    for key in ("fee_components", "unfilled_policy", "tail_loss_definition", "turnover_definition"):
        text(execution.get(key), "execution." + key)

    observations = documents["observations"]
    require(observations.get("mode") == "HISTORICAL_COMPLETE_LABELS", "当前仅支持有完整标签日期的历史样本清单")
    cutoff = day(observations.get("data_cutoff"))
    rows = observations.get("rows")
    require(isinstance(rows, list) and bool(rows), "共同观察清单为空")
    seen = set()
    counts = {key: 0 for key in spec["partitions"]}
    for row in rows:
        require(isinstance(row, dict), "观察记录格式错误")
        identity = row.get("security_id")
        require(type(identity) is int and identity in securities_by_id, "观察标的不在冻结标的池")
        observed = day(row.get("observation_date"))
        require((identity, observed) not in seen, "观察事件重复")
        seen.add((identity, observed))
        listed, delisted = securities_by_id[identity]
        require(listed <= observed and (delisted is None or observed < delisted), "观察日在上市前或退市后")
        require(day(row.get("input_cutoff")) <= observed, "输入截止日晚于观察日")
        effective = [status for status in status_evidence if status["security_id"] == identity
                     and day(status["effective_start_date"]) <= observed
                     and (status.get("effective_end_date") is None or observed <= day(status["effective_end_date"]))
                     and day(status["source_published_date"]) <= day(row["input_cutoff"])]
        require(bool(effective), "观察日缺少当时已公开的状态证据")
        states = {(status["listed"], status["st"]) for status in effective}
        require(states == {(True, False)}, "观察日状态证据冲突、未上市或ST")
        partition = row.get("partition")
        require(partition in counts, "观察记录分区无效")
        window = spec["partitions"][partition]
        require(day(window["start"]) <= observed <= day(window["end"]), "观察日越过所属分区")
        bars = row.get("bar_dates")
        require(isinstance(bars, list) and len(bars) == 21, "每条观察需从观察日起连续21根实际可用日K日期")
        bars = [day(value) for value in bars]
        require(bars == sorted(set(bars)) and bars[0] == observed, "实际日K日期重复、倒序或起点不符")
        require(all(value in session_set for value in bars), "实际日K日期不在交易日历")
        require(delisted is None or bars[-1] < delisted, "日K或标签越过退市日")
        require(day(row.get("entry_date")) == bars[1], "进入日不是观察日之后下一根实际日K")
        labels = row.get("label_dates")
        require(isinstance(labels, dict) and set(labels) == {"5", "10", "20"}, "三周期标签日期缺失")
        for horizon in spec["horizons"]:
            require(day(labels[str(horizon)]) == bars[horizon], "标签日期不是第N根持有日K")
        require(bars[-1] <= cutoff and bars[-1] <= day(window["label_end"]), "标签未成熟或越过冻结截止")
        # No return/price fields: preregistration binds indices without opening holdout outcomes.
        require(set(row) == {"security_id", "observation_date", "input_cutoff", "partition",
                             "bar_dates", "entry_date", "label_dates"}, "观察清单只接受日期索引，不接受留出收益/价格")
        counts[partition] += 1
    require(all(counts.values()), "开发、校准、最终留出都必须有共同观察记录")
    validation = execution.get("portfolio_validation", {})
    if isinstance(validation, dict) and validation.get("joint_inference_plan") is not None:
        from research_joint_inference import compile_plan
        return compile_plan(spec, documents)
    return None


def register(spec_path, output):
    spec_path = Path(spec_path)
    spec = read_json(spec_path)
    validate(spec)
    files, joint_plan = load_evidence(spec, spec_path.resolve().parent, with_joint_plan=True)
    # Seal local copies so later source changes cannot silently change this protocol.
    for key in EVIDENCE_KEYS:
        spec["evidence"][key]["path"] = "evidence/" + key + ".snapshot"
    payload = canonical(spec)
    identity = checksum(payload.encode("utf-8"))
    target = Path(output) / identity
    if target.exists():
        verify(target)
        require(read_json(target / "protocol.json")["payload"] == payload, "已存在协议身份冲突")
        return target
    Path(output).mkdir(parents=True, exist_ok=True)
    target.mkdir()  # Exclusive creation: concurrent registration must not overwrite a sealed record.
    (target / "evidence").mkdir()
    for key, data in files.items():
        with (target / "evidence" / (key + ".snapshot")).open("xb") as stream:
            stream.write(data)
    envelope = {"schema_version": SCHEMA, "status": "REGISTERED_RESEARCH_ONLY",
                "registered_at_utc": datetime.now(timezone.utc).isoformat(),
                "payload_sha256": identity, "payload": payload}
    with (target / "protocol.json").open("x", encoding="utf-8", newline="\n") as stream:
        stream.write(json.dumps(envelope, ensure_ascii=False, indent=2) + "\n")
    if joint_plan is not None:
        import research_joint_inference as joint
        with (target / joint.SNAPSHOT).open("x", encoding="utf-8", newline="\n") as stream:
            stream.write(canonical(joint.envelope(identity, joint_plan)))
    verify(target)
    return target


def verify(target):
    target = Path(target)
    envelope = read_json(target / "protocol.json")
    require(envelope.get("schema_version") == SCHEMA
            and envelope.get("status") == "REGISTERED_RESEARCH_ONLY", "登记状态不支持")
    payload = envelope.get("payload")
    require(isinstance(payload, str), "协议正文缺失")
    identity = checksum(payload.encode("utf-8"))
    require(identity == envelope.get("payload_sha256") == target.name, "协议checksum或目录身份不一致")
    spec = json.loads(payload, object_pairs_hook=unique_object)
    validate(spec)
    for key in EVIDENCE_KEYS:
        require(spec["evidence"][key]["path"] == "evidence/" + key + ".snapshot", "封存证据路径不合法")
    _, joint_plan = load_evidence(spec, target, with_joint_plan=True)
    if joint_plan is not None:
        import research_joint_inference as joint
        require((target / joint.SNAPSHOT).is_file(), "事前联合计划封存缺失，不能追认或覆盖")
        require(read_json(target / joint.SNAPSHOT) == joint.envelope(identity, joint_plan), "事前联合计划封存缺失/内容不一致，不能追认或覆盖")
    else:
        require(not (target / "joint-inference-plan.json").exists(), "旧协议未声明联合计划，不能附加文件冒充事前登记")
    return spec


def main():
    parser = argparse.ArgumentParser(description="E0研究评价预注册；不训练、不连接数据库")
    commands = parser.add_subparsers(dest="command", required=True)
    create = commands.add_parser("register")
    create.add_argument("--spec", required=True)
    create.add_argument("--output", default="artifacts/quant-ml/protocols")
    check = commands.add_parser("verify")
    check.add_argument("--bundle", required=True)
    args = parser.parse_args()
    try:
        if args.command == "register":
            print(register(args.spec, args.output))
        else:
            verify(args.bundle)
            print("协议及六份证据校验通过；仅研究登记，不代表验证通过或允许正式接入。")
    except (ValueError, OSError, KeyError, TypeError) as error:
        parser.exit(2, "预注册拒绝：" + str(error) + "\n")


if __name__ == "__main__":
    main()
