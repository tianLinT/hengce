"""Frozen common industry basket diagnostics, including cash. Not industry-neutral alpha."""

from decimal import Decimal, ROUND_HALF_UP

from register_research_protocol import canonical, checksum, day, number, require
from research_labels import sourced

DEFINITION = "NET_PORTFOLIO_MINUS_GROSS_FROZEN_INDUSTRY_BASKET"


def digest(value):
    return checksum(canonical(value).encode("utf-8"))


def build(spec, evidence, payload, sessions):
    config = evidence["execution"].get("portfolio_benchmark")
    empty = {"status": "NOT_CONFIGURED", "daily": [], "total_return_pct": None,
             "source_authenticity": "DECLARATIONS_ONLY", "formal_allowed": False}
    if config is None:
        return empty
    require(isinstance(config, dict) and config.get("method") == "FROZEN_INDUSTRY_BASKET_BUY_AND_HOLD"
            and config.get("definition") == spec.get("benchmark_definition") == DEFINITION
            and config.get("cash_return_policy") == "ZERO" and config.get("index_basis") == "CNY_TOTAL_RETURN_INDEX",
            "行业基准定义/现金/总收益指数政策未冻结或与协议不一致")
    known = config.get("weights_known_date")
    require(isinstance(config.get("series_identity"), str) and 0 < len(config["series_identity"].strip()) <= 200, "须冻结行业序列提供方/版本身份")
    require(day(known) < day(sessions[0]), "行业权重必须在首观察日前已知，禁止用未来行业重选权重")
    weights = config.get("weights")
    require(isinstance(weights, list) and 1 <= len(weights) <= 30, "行业篮子须为1～30项")
    by_id, total_weight = {}, Decimal(0)
    for row in weights:
        require(isinstance(row, dict) and isinstance(row.get("industry_id"), str) and 0 < len(row["industry_id"].strip()) <= 100
                and row["industry_id"] not in by_id, "行业标识无效或重复")
        number(row.get("weight_pct"), "行业权重", strictly_positive=True)
        by_id[row["industry_id"]] = Decimal(str(row["weight_pct"]))
        total_weight += by_id[row["industry_id"]]
    require(total_weight <= Decimal(str(evidence["execution"]["portfolio_ledger"]["max_gross_weight_pct"])) <= 100,
            "行业篮子不能超过共同最大总仓位，或出现隐含杠杆")
    source = payload.get("industry_benchmark")
    if source is None:
        return dict(empty, status="BENCHMARK_SOURCE_MISSING")
    require(isinstance(source, dict) and source.get("schema_version") == "hengce.quant.industry-benchmark-source.v1"
            and source.get("index_basis") == "CNY_TOTAL_RETURN_INDEX" and source.get("series_identity") == config["series_identity"],
            "不能混用价格指数、未知币种或其他行业序列身份")
    source_weights = sourced(source, "weights")
    require(source_weights == weights and source.get("weights_known_date") == known, "行业来源权重/已知日期与冻结方案不一致")
    require(day(source.get("data_cutoff")) >= day(sessions[-1]), "行业指数来源截止不足")
    rows = sourced(source, "rows")
    require(isinstance(rows, list) and len(rows) <= 30000, "行业序列格式/数量无效")
    levels = {}
    for row in rows:
        require(isinstance(row, dict), "行业序列行无效")
        key = (row.get("industry_id"), row.get("date"))
        require(key[0] in by_id and key[1] in sessions and key not in levels, "行业序列重复或超出冻结行业/日期")
        number(row.get("level"), "行业总收益指数", strictly_positive=True)
        levels[key] = Decimal(str(row["level"]))
    missing = [{"industry_id": identity, "date": value} for identity in by_id for value in sessions if (identity, value) not in levels]
    if missing:
        return dict(empty, status="BENCHMARK_LEVELS_INCOMPLETE", missing=missing,
                    expected_rows=len(by_id) * len(sessions), observed_rows=len(levels))
    initial = Decimal(str(evidence["execution"]["portfolio_ledger"]["initial_cash_cny"]))
    daily = []
    for value in sessions:
        fraction = (100 - total_weight) / 100 + sum((weight / 100 * levels[(identity, value)] / levels[(identity, sessions[0])]
                                                    for identity, weight in by_id.items()), Decimal(0))
        nav = initial * fraction
        require(nav.is_finite() and 0 < nav <= Decimal("1000000000000"), "行业篮子金额超出有界范围")
        nav = nav.quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)
        daily.append({"date": value, "gross_benchmark_nav_cny": float(nav)})
    total = float((Decimal(str(daily[-1]["gross_benchmark_nav_cny"])) / initial - 1) * 100)
    return {"status": "COMPLETE_DESCRIPTIVE_ONLY", "definition": DEFINITION, "daily": daily, "total_return_pct": total,
            "valuation_basis": "NORMALIZED_FROZEN_BASKET_INDEX_NOT_ACCOUNT_NAV",
            "cash_weight_pct": float(100 - total_weight), "weights_known_date": known, "config_sha256": digest(config),
            "source_rows_sha256": source["rows_sha256"], "source_authenticity": "DECLARATIONS_ONLY", "formal_allowed": False,
            "note": "共同冻结行业总收益篮子，余款零收益现金；毛基准不扣交易费。相对收益包含仓位/择时差异，不是行业中性alpha。"}


def attach(spec, evidence, payload, sessions, arms, comparisons):
    benchmark = build(spec, evidence, payload, sessions)
    for arm in arms.values():
        ready = benchmark["status"] == "COMPLETE_DESCRIPTIVE_ONLY" and arm["status"] == "COMPLETE_DESCRIPTIVE_ONLY"
        arm["industry_comparison"] = {"status": "FIXED_BASKET_DESCRIPTIVE_ONLY" if ready else "INCOMPLETE",
                                      "net_minus_gross_basket_pp": arm["risk"]["total_return_pct"] - benchmark["total_return_pct"] if ready else None,
                                      "portfolio_return_basis": arm["risk"].get("return_basis") if ready else None,
                                      "formal_allowed": False}
    baseline = arms["A_BASELINE"]["industry_comparison"]
    for name, comparison in comparisons.items():
        candidate = arms[name]["industry_comparison"]
        ready = baseline["status"] == candidate["status"] == "FIXED_BASKET_DESCRIPTIVE_ONLY"
        comparison["fixed_industry_basket_excess_delta_pp"] = candidate["net_minus_gross_basket_pp"] - baseline["net_minus_gross_basket_pp"] if ready else None
    return benchmark
