"""Bind E1/E2/E4 computations to an E0 bundle and seal local, replayable run records."""

import argparse
import json
from pathlib import Path

import research_adoption
import research_calibration
import research_expected_value
import research_attempt_family
import research_labels
import research_scenarios
import research_comparison
import research_portfolio
import research_portfolio_validation
from register_research_protocol import canonical, checksum, read_json, require, verify


def context(bundle):
    spec = verify(bundle)
    root = Path(bundle)
    evidence = {key: read_json(root / item["path"]) for key, item in spec["evidence"].items()}
    return spec, evidence


def configured(evidence, component):
    parameters = evidence["variants"]["arms"]["B_CALIBRATION_EV"]["parameters"]["calibration_ev"]
    value = parameters.get(component)
    require(isinstance(value, dict) and bool(value), "协议未冻结组件配置：" + component)
    return value


def bind_rows(rows, evidence, spec, partition, horizon):
    require(type(horizon) is int and horizon in spec["horizons"], "未登记该观察周期")
    require(isinstance(rows, list) and bool(rows), "组件样本为空")
    expected = {(row["security_id"], row["observation_date"]): row for row in evidence["observations"]["rows"]
                if row["partition"] == partition}
    contexts = evidence["universe"].get("observation_contexts", [])
    require(isinstance(contexts, list), "冻结分层上下文格式错误")
    frozen_contexts = {}
    all_observations = {(row["security_id"], row["observation_date"]) for row in evidence["observations"]["rows"]}
    for item in contexts:
        key = (item.get("security_id"), item.get("observation_date"))
        require(key in all_observations and key not in frozen_contexts and isinstance(item.get("strata"), dict),
                "冻结分层上下文重复或不在观察清单")
        frozen_contexts[key] = item["strata"]
    actual = set()
    for row in rows:
        key = (row.get("security_id"), row.get("observation_date"))
        require(key in expected and key not in actual, "组件样本不在冻结分区或重复")
        actual.add(key)
        require(row.get("horizon") == horizon and row.get("label_date") == expected[key]["label_dates"][str(horizon)],
                "组件标签日期/周期与冻结清单不一致")
        require(row.get("partition", partition) == partition, "组件分区声明与实际任务不一致")
        require(isinstance(row.get("strata", {}), dict)
                and row.get("strata", {}) == frozen_contexts.get(key, {}), "分层信息未绑定冻结来源或被更改")
    require(actual == set(expected), "组件遗漏冻结样本；不得只保留有利结果，缺失政策须另行预注册")


def implementation_identity():
    root = Path(__file__).resolve().parent
    names = ("research_pipeline.py", "research_calibration.py", "research_expected_value.py",
             "research_adoption.py", "research_attempt_family.py", "research_labels.py", "research_scenarios.py",
             "research_comparison.py", "research_portfolio.py", "research_industry_benchmark.py",
             "research_portfolio_validation.py", "research_portfolio_uncertainty.py", "research_source_audit.py",
             "research_pretrade_risk.py", "research_cash_flows.py", "research_dividends.py",
             "research_deferred_dividend_tax.py", "research_share_reorganizations.py", "research_bonus_entitlements.py",
             "research_bonus_valuations.py", "research_bonus_tax.py", "research_bonus_tax_revisions.py", "research_corporate_timeline.py",
             "research_corporate_registration.py", "research_mixed_corporate.py", "research_industry_attribution.py",
             "research_window_summary.py", "research_joint_inference.py", "register_research_protocol.py")
    return {name: checksum((root / name).read_bytes()) for name in names}


def verify_record(path):
    envelope = read_json(path)
    require(envelope.get("schema_version") == "hengce.quant.research-run.v1", "运行记录版本错误")
    payload = envelope.get("payload")
    require(isinstance(payload, str) and checksum(payload.encode("utf-8")) == envelope.get("payload_sha256"),
            "运行记录checksum不一致")
    body = json.loads(payload)
    identity = checksum(canonical(body["request"]).encode("utf-8"))
    require(identity == body.get("run_id") == Path(path).stem, "运行记录身份不一致")
    require(body.get("research_only") is True and body.get("formal_allowed") is False, "运行记录用途异常")
    return body


def seal(output, request, result):
    run_id = checksum(canonical(request).encode("utf-8"))
    root = Path(output) / request["protocol_sha256"]
    root.mkdir(parents=True, exist_ok=True)
    target = root / (run_id + ".json")
    body = {"run_id": run_id, "research_only": True, "formal_allowed": False,
            "request": request, "result": result}
    if target.exists():
        require(verify_record(target) == body, "相同输入的运行结果变化，拒绝覆盖")
        return target
    payload = canonical(body)
    envelope = {"schema_version": "hengce.quant.research-run.v1", "payload": payload,
                "payload_sha256": checksum(payload.encode("utf-8"))}
    with target.open("x", encoding="utf-8", newline="\n") as stream:
        stream.write(canonical(envelope) + "\n")
    verify_record(target)
    return target


def reserve_attempt(output, protocol_id, attempt, run_id, family_id=None):
    root = Path(output) / protocol_id / "attempts"
    root.mkdir(parents=True, exist_ok=True)
    target = root / (str(attempt) + ".json")
    reservation = {"attempt_number": attempt, "run_id": run_id, "protocol_sha256": protocol_id}
    if family_id is not None:
        reservation["family_sha256"] = family_id
    if target.exists():
        require(read_json(target) == reservation, "该尝试序号已绑定其他输入，不能替换失败报告")
        return
    require(family_id is not None or attempt == 1 or (root / (str(attempt - 1) + ".json")).exists(),
            "尝试序号必须连续，不能跳过登记")
    with target.open("x", encoding="utf-8") as stream:
        stream.write(canonical(reservation))


def bind_label_source(label_record, protocol_id, operation, rows, implementation):
    source = verify_record(label_record)
    require(source["request"]["protocol_sha256"] == protocol_id and source["request"]["operation"] == "build-labels",
            "标签来源来自其他协议/操作")
    require(source["request"]["implementation"] == implementation, "标签实现身份变化")
    labels = {(row["security_id"], row["observation_date"]): row for row in source["result"]["labels"]}
    require(len(labels) == len(rows), "标签来源与组件样本数量不一致")
    for row in rows:
        label = labels.get((row.get("security_id"), row.get("observation_date")))
        require(label is not None and row.get("horizon") == label["horizon"] and row.get("label_date") == label["label_date"],
                "组件未绑定同一原始标签")
        if operation in ("fit-scenarios", "evaluate-scenarios"):
            require(label["payoff_status"] in ("AVAILABLE", "CASH_IDENTITY")
                    and row.get("scenario") == label["payoff_scenario"], "四结果类别与成交标签不一致或未知")
        elif operation == "fit-payoffs":
            require(label["payoff_status"] in ("AVAILABLE", "CASH_IDENTITY")
                    and row.get("scenario") == label["payoff_scenario"]
                    and row.get("gross_return_pct") == label["actual_trade_gross_return_pct"], "盈亏与成交来源不一致或未知")
        else:
            require(label["outcome"] is not None and row.get("event") == label["event"]
                    and row.get("outcome") == label["outcome"], "事件结果与原始标签不一致或无法判定")
    return source["run_id"]


def bound_model(path, protocol_id, operation, implementation, config):
    require(path is not None, "缺少封存组件模型运行记录")
    record = verify_record(path)
    require(record["request"]["protocol_sha256"] == protocol_id and record["request"]["operation"] == operation,
            "组件模型来自其他协议/操作")
    require(record["request"]["implementation"] == implementation, "组件模型实现身份变化")
    require(record["result"]["config"] == config, "组件模型与协议冻结配置不一致")
    require(record["request"].get("input_source_status") == "BOUND_TO_SEALED_LABELS", "组件模型未绑定原始标签来源")
    return record


def run(bundle, operation, rows_or_report, output, model_record=None, label_record=None, payoff_record=None):
    spec, evidence = context(bundle)  # A draft inventory cannot enter this pipeline.
    protocol_id = checksum(canonical(spec).encode("utf-8"))
    request = {"protocol_sha256": protocol_id, "operation": operation,
               "inputs": rows_or_report, "implementation": implementation_identity()}
    if operation in ("fit-calibration", "fit-payoffs", "evaluate-calibration", "fit-scenarios", "evaluate-scenarios"):
        component = "scenarios" if operation in ("fit-scenarios", "evaluate-scenarios") else "payoffs" if operation == "fit-payoffs" else "calibration"
        config = configured(evidence, component)
        if label_record is None:
            require(component != "scenarios" and config.get("source_labels_required") is not True, "协议要求原始标签来源，不能直接提交结果")
            request["input_source_status"] = "UNVERIFIED_COMPONENT_INPUT"
        else:
            if operation == "fit-payoffs":
                require(config.get("slippage_treatment") == evidence["execution"].get("label_builder", {}).get("slippage_treatment")
                        and config.get("slippage_treatment") is not None, "盈亏模型与成交标签滑点口径未对齐")
            request["label_run_id"] = bind_label_source(label_record, protocol_id, operation, rows_or_report, request["implementation"])
            request["label_record_sha256"] = checksum(Path(label_record).read_bytes())
            request["input_source_status"] = "BOUND_TO_SEALED_LABELS"
    if operation == "build-labels":
        config = evidence["execution"].get("label_builder")
        require(isinstance(config, dict) and bool(config), "协议未冻结标签生成规则")
        for key in ("round_trip_cost_pct", "slippage_pct"):
            require(config.get(key) == spec[key], "标签成本与协议不一致")
        partition, cases = rows_or_report.get("partition"), rows_or_report.get("cases")
        require(partition in spec["partitions"] and isinstance(cases, list) and bool(cases), "标签批次缺少分区或原始来源")
        expected = {(row["security_id"], row["observation_date"]): row for row in evidence["observations"]["rows"]
                    if row["partition"] == partition}
        actual = [(row.get("security_id"), row.get("observation_date")) for row in cases]
        require(len(actual) == len(set(actual)) and set(actual) == set(expected), "原始标签批次漏选/重复或跨分区")
        result_rows = [research_labels.build(expected[(case["security_id"], case["observation_date"])],
                                            case.get("market_evidence"), case.get("execution_evidence"), config,
                                            spec["evidence"]["execution"]["sha256"], case.get("benchmark_evidence")) for case in cases]
        result = {"labels": result_rows, "research_only": True, "formal_allowed": False,
                  "known_event_count": sum(row["outcome"] is not None for row in result_rows),
                  "unknown_event_count": sum(row["outcome"] is None for row in result_rows)}
    elif operation == "fit-calibration":
        config = configured(evidence, "calibration")
        require(config["prior"]["label_end"] <= spec["partitions"]["development"]["label_end"], "先验越过协议开发区")
        bind_rows(rows_or_report, evidence, spec, "calibration", config["horizon"])
        result = research_calibration.fit(rows_or_report, config)
    elif operation == "fit-payoffs":
        config = configured(evidence, "payoffs")
        require(config["development_label_end"] <= spec["partitions"]["development"]["label_end"], "盈亏估计越过协议开发区")
        bind_rows(rows_or_report, evidence, spec, "development", config["horizon"])
        result = research_expected_value.fit_payoffs(rows_or_report, config)
    elif operation == "fit-scenarios":
        config = configured(evidence, "scenarios")
        require(config["prior"]["label_end"] <= spec["partitions"]["development"]["label_end"], "四结果先验越过协议开发区")
        bind_rows(rows_or_report, evidence, spec, "calibration", config["horizon"])
        result = research_scenarios.fit(rows_or_report, config)
    elif operation == "evaluate-scenarios":
        config = configured(evidence, "scenarios")
        source = bound_model(model_record, protocol_id, "fit-scenarios", request["implementation"], config)
        bind_rows(rows_or_report, evidence, spec, "final_holdout", config["horizon"])
        request.update(model_run_id=source["run_id"], model_record_sha256=checksum(Path(model_record).read_bytes()))
        result = research_scenarios.evaluate(source["result"], rows_or_report)
    elif operation == "estimate-expected-value":
        config = configured(evidence, "scenarios")
        payoff_config = configured(evidence, "payoffs")
        require(config["horizon"] == payoff_config["horizon"], "四结果概率与盈亏幅度周期不一致")
        source = bound_model(model_record, protocol_id, "fit-scenarios", request["implementation"], config)
        payoffs = bound_model(payoff_record, protocol_id, "fit-payoffs", request["implementation"], payoff_config)
        bind_rows(rows_or_report, evidence, spec, "final_holdout", config["horizon"])
        predictions = research_scenarios.predict(source["result"], rows_or_report)
        estimates = []
        for prediction in predictions:
            if prediction["probabilities"] is None:
                estimate = {"status": "INSUFFICIENT_SCENARIO_SUPPORT", "expected_net_pct": None, "buy_allowed": False}
            else:
                estimate = research_expected_value.expected_value(payoffs["result"], prediction["probabilities"],
                                                                  prediction["observation_date"], spec["round_trip_cost_pct"], spec["slippage_pct"])
            estimates.append(dict(prediction, expected_value=estimate))
        request.update(model_run_id=source["run_id"], model_record_sha256=checksum(Path(model_record).read_bytes()),
                       payoff_run_id=payoffs["run_id"], payoff_record_sha256=checksum(Path(payoff_record).read_bytes()))
        result = {"estimates": estimates, "research_only": True, "formal_allowed": False, "buy_allowed": False}
    elif operation == "evaluate-calibration":
        require(model_record is not None, "需指定封存校准模型运行记录")
        source = verify_record(model_record)
        require(source["request"]["protocol_sha256"] == protocol_id
                and source["request"]["operation"] == "fit-calibration", "模型运行记录来自其他协议/操作")
        require(source["request"]["implementation"] == request["implementation"], "实现版本改变，需新协议/重新核验")
        config = configured(evidence, "calibration")
        require(source["result"]["config"] == config, "模型配置与协议不一致")
        bind_rows(rows_or_report, evidence, spec, "final_holdout", config["horizon"])
        request["model_run_id"] = source["run_id"]
        request["model_record_sha256"] = checksum(Path(model_record).read_bytes())
        result = research_calibration.evaluate(source["result"], rows_or_report)
    elif operation in ("build-portfolio-comparison", "build-portfolio-validation"):
        attempt = rows_or_report.get("attempt_number")
        require(type(attempt) is int and 1 <= attempt <= spec["max_attempts"], "组合评价超出预注册尝试次数")
        request["family_sha256"] = research_attempt_family.family_identity(evidence)
        run_id = checksum(canonical(request).encode("utf-8"))
        family_id = research_attempt_family.reserve(output, spec, evidence, attempt, run_id)
        reserve_attempt(output, protocol_id, attempt, run_id, family_id)
        result = (research_portfolio.generate if operation == "build-portfolio-comparison" else research_portfolio_validation.generate)(spec, evidence, rows_or_report)
        result["attempt_number"] = attempt
    elif operation == "generate-comparison":
        require(rows_or_report.get("partition") in spec["partitions"], "对照来源分区缺失")
        paths = rows_or_report.get("arm_records")
        require(isinstance(paths, dict) and set(paths) == set(research_comparison.ARMS), "四组来源运行记录缺失")
        attempt = rows_or_report.get("attempt_number")
        require(type(attempt) is int and 1 <= attempt <= spec["max_attempts"], "对照生成超出预注册尝试次数")
        request["source_record_sha256"] = {arm: checksum(Path(path).read_bytes()) for arm, path in paths.items()}
        request["family_sha256"] = research_attempt_family.family_identity(evidence)
        run_id = checksum(canonical(request).encode("utf-8"))
        family_id = research_attempt_family.reserve(output, spec, evidence, attempt, run_id)
        reserve_attempt(output, protocol_id, attempt, run_id, family_id)
        records = {arm: verify_record(path) for arm, path in paths.items()}
        result = research_comparison.generate(spec, evidence, records, request["implementation"], rows_or_report["partition"])
        result["attempt_number"] = attempt
    elif operation == "classify-comparison":
        require(rows_or_report.get("protocol_sha256") == protocol_id, "对照报告未绑定该协议")
        attempt = rows_or_report.get("attempt_number")
        require(type(attempt) is int and 1 <= attempt <= spec["max_attempts"], "对照尝试超出预注册上限")
        request["family_sha256"] = research_attempt_family.family_identity(evidence)
        run_id = checksum(canonical(request).encode("utf-8"))
        # Reserve before classification. A failed/incomplete attempt is not silently reusable.
        family_id = research_attempt_family.reserve(output, spec, evidence, attempt, run_id)
        reserve_attempt(output, protocol_id, attempt, run_id, family_id)
        result = research_adoption.classify(spec, rows_or_report)
    else:
        raise ValueError("不支持的研究操作")
    return seal(output, request, result)


def main():
    parser = argparse.ArgumentParser(description="E1/E2/E4协议绑定研究执行，不启用正式策略")
    parser.add_argument("operation", choices=("build-labels", "fit-calibration", "fit-payoffs", "evaluate-calibration",
                                             "fit-scenarios", "evaluate-scenarios", "estimate-expected-value",
                                             "generate-comparison", "build-portfolio-comparison", "build-portfolio-validation", "classify-comparison"))
    parser.add_argument("--bundle", required=True)
    parser.add_argument("--input", required=True)
    parser.add_argument("--model-record")
    parser.add_argument("--label-record")
    parser.add_argument("--payoff-record")
    parser.add_argument("--output", default="artifacts/quant-ml/research-runs")
    args = parser.parse_args()
    try:
        target = run(args.bundle, args.operation, read_json(args.input), args.output, args.model_record, args.label_record, args.payoff_record)
        print("研究记录已封存，不代表正式允许：" + str(target))
    except (ValueError, KeyError, TypeError, OSError) as error:
        parser.exit(2, "研究任务拒绝：" + str(error) + "\n")


if __name__ == "__main__":
    main()
