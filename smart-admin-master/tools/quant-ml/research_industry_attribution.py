"""Prior-close industry exposure algebra. Residuals are not selection alpha or causal timing."""

import math
from collections import defaultdict
from decimal import Decimal

from register_research_protocol import day, number, require
from research_labels import digest, sourced
from research_source_audit import timestamp


KEY = "portfolio_industry_attribution"
STATUS = "EXPOSURE_ATTRIBUTION_DESCRIPTIVE_ONLY"
COMPONENTS = ("capital_deployment_pp", "industry_mix_pp", "net_residual_pp", "benchmark_rounding_pp")
CLASS_FIELDS = {"classification_id", "security_id", "industry_id", "effective_start_date", "effective_end_date", "known_at_utc", "source_reference"}
TOLERANCE = Decimal("1e-10")


def validate_policy(policy):
    expected = {"schema_version": "hengce.quant.industry-attribution-policy.v1", "method": "PRIOR_CLOSE_EXPOSURE_GEOMETRIC_DIFFERENCE",
                "exposure_basis": "ACTUAL_SHARES_PLUS_EXPLICIT_PENDING_BONUS", "cash_return_policy": "ZERO",
                "residual_policy": "NET_RESIDUAL_INCLUDES_TRADING_TAX_FEES_NOT_ALPHA",
                "classification_policy": "EFFECTIVE_AND_KNOWN_AT_PRIOR_CLOSE", "linking_policy": "PORTFOLIO_PREFIX_BENCHMARK_SUFFIX"}
    require(isinstance(policy, dict) and set(policy) == set(expected) | {"max_rows"}
            and all(policy[key] == value for key, value in expected.items()), "行业归因政策格式/方法不支持")
    require(type(policy["max_rows"]) is int and 1 <= policy["max_rows"] <= 30000, "行业归因记录预算须为1～30000整数")


def positive(value, name):
    number(value, name, strictly_positive=True)
    return Decimal(str(value))


def output(value):
    result = float(value)
    require(value.is_finite() and math.isfinite(result), "行业归因数值超过有限范围")
    return result


def context(evidence, payload, sessions, ids, benchmark, budget):
    require(benchmark.get("status") == "COMPLETE_DESCRIPTIVE_ONLY", "须先有完整共同总收益行业篮子")
    source = payload["industry_benchmark"]
    weights = {row["industry_id"]: Decimal(str(row["weight_pct"])) / 100 for row in evidence["execution"]["portfolio_benchmark"]["weights"]}
    require((len(sessions) - 1) * len(weights) <= budget, "行业逐日归因超过冻结预算，不截断日期或行业")
    coverage, rows = sourced(source, "classification_coverage"), sourced(source, "industry_classifications")
    require(isinstance(coverage, dict) and set(coverage) == {"security_ids", "start_date", "end_date", "complete"}
            and coverage["complete"] is True and coverage["security_ids"] == ids
            and all(type(value) is int for value in coverage["security_ids"])
            and coverage["start_date"] == sessions[0] and coverage["end_date"] == sessions[-2], "行业归属须完整覆盖全部冻结证券与此前收盘日")
    require(isinstance(rows, list) and len(rows) <= budget, "行业归属清单格式/数量超过预算")
    by_security, identities = defaultdict(list), set()
    for row in rows:
        require(isinstance(row, dict) and set(row) == CLASS_FIELDS, "行业归属字段不完整")
        identity = row["classification_id"]
        require(isinstance(identity, str) and 0 < len(identity.strip()) <= 160 and identity not in identities, "行业归属身份重复/无效")
        identities.add(identity)
        require(type(row["security_id"]) is int and row["security_id"] in ids and row["industry_id"] in weights
                and row["industry_id"].strip().upper() not in ("UNKNOWN", "UNCLASSIFIED", "N/A", "未知"), "行业归属未知/证券越界或不在共同篮子序列中")
        start = day(row["effective_start_date"])
        end = day(row["effective_end_date"]) if row["effective_end_date"] is not None else None
        require(end is None or start <= end, "行业归属有效区间倒退")
        timestamp(row["known_at_utc"])
        require(isinstance(row["source_reference"], str) and 0 < len(row["source_reference"].strip()) <= 1000, "行业归属缺来源")
        by_security[row["security_id"]].append(row)
    classifications = {}
    for security in ids:
        for date in sessions[:-1]:
            matches = [row for row in by_security[security] if row["effective_start_date"] <= date
                       and (row["effective_end_date"] is None or date <= row["effective_end_date"])
                       and timestamp(row["known_at_utc"]) <= timestamp(date + "T07:00:00Z")]
            require(len(matches) == 1, "行业归属缺失/重叠或此前收盘尚不可见，不能事后借用/挑最新：" + str(security) + "/" + date)
            classifications[(security, date)] = matches[0]
    levels = {(row["industry_id"], row["date"]): Decimal(str(row["level"])) for row in sourced(source, "rows")}
    bindings = [{"security_id": key[0], "date": key[1], "classification_id": row["classification_id"]}
                for key, row in sorted(classifications.items())]
    return weights, classifications, levels, digest(bindings)


def arm_attribution(arm, benchmark, sessions, initial, weights, classifications, levels):
    require(arm.get("status") == "COMPLETE_DESCRIPTIVE_ONLY" and isinstance(arm.get("risk"), dict) and arm["risk"].get("total_return_pct") is not None,
            "账户估值/税务/历史绩效不完整，不能把缺口归入零收益")
    daily, basket = arm["daily"], benchmark["daily"]
    require([row["date"] for row in daily] == [row["date"] for row in basket] == sessions, "行业归因不能错配/漏掉共同日期")
    require(positive(daily[0]["performance_nav_cny"], "首日单位净值") == positive(daily[0]["nav_cny"], "首日账户净值")
            == positive(basket[0]["gross_benchmark_nav_cny"], "首日基准净值") == initial, "行业归因须从共同空期初首日净值开始")
    cash_weight = 1 - sum(weights.values(), Decimal(0))
    steps = []
    for prior, current, previous_basket, current_basket in zip(daily, daily[1:], basket, basket[1:]):
        previous_date, date = prior["date"], current["date"]
        nav = positive(prior["nav_cny"], "前日流后净值")
        rp = positive(current["nav_before_external_flow_cny"], "本日流前净值") / nav - 1
        unit_return = positive(current["performance_nav_cny"], "本日单位净值") / positive(prior["performance_nav_cny"], "前日单位净值") - 1
        require(abs(rp - unit_return) * 100 <= TOLERANCE, "账户单位收益与流前/流后净值不一致")
        rb = positive(current_basket["gross_benchmark_nav_cny"], "行业篮子净值") / positive(previous_basket["gross_benchmark_nav_cny"], "前日行业篮子净值") - 1
        fractions = {identity: weight * levels[(identity, previous_date)] / levels[(identity, sessions[0])] for identity, weight in weights.items()}
        denominator = cash_weight + sum(fractions.values(), Decimal(0))
        wb = {identity: value / denominator for identity, value in fractions.items()}
        wp, seen, used_classifications = defaultdict(Decimal), set(), set()
        for position in prior["positions"]:
            identity = position["security_id"]
            require(type(identity) is int and identity not in seen and (identity, previous_date) in classifications,
                    "前日实际敞口标的重复/无当时行业归属")
            seen.add(identity)
            value = position.get("risk_exposure_value_cny", position.get("market_value_cny"))
            number(value, "前日实际股份及显式待到账权益敞口")
            classification = classifications[(identity, previous_date)]
            wp[classification["industry_id"]] += Decimal(str(value)) / nav
            used_classifications.add(classification["classification_id"])
        returns = {identity: levels[(identity, date)] / levels[(identity, previous_date)] - 1 for identity in weights}
        invested_p, invested_b = sum(wp.values(), Decimal(0)), sum(wb.values(), Decimal(0))
        exact_rb = sum((wb[identity] * returns[identity] for identity in weights), Decimal(0))
        shadow = sum((wp[identity] * returns[identity] for identity in weights), Decimal(0))
        deployment = (invested_p - invested_b) * exact_rb / invested_b
        mix = {identity: (wp[identity] - invested_p * wb[identity] / invested_b) * returns[identity] for identity in weights}
        components = dict(zip(COMPONENTS, (deployment, sum(mix.values(), Decimal(0)), rp - shadow, exact_rb - rb)))
        require(abs(sum(components.values(), Decimal(0)) - (rp - rb)) * 100 <= TOLERANCE, "逐日行业贡献与净超额不守恒")
        steps.append({"date": date, "prior_close_date": previous_date, "portfolio_return": rp, "benchmark_return": rb,
                      "portfolio_equity_weight": invested_p, "benchmark_equity_weight": invested_b,
                      "classification_ids": sorted(used_classifications), "components": components, "industry_mix": mix,
                      "industries": [{"industry_id": identity, "portfolio_prior_weight_pct": output(wp[identity] * 100),
                                      "benchmark_prior_weight_pct": output(wb[identity] * 100), "industry_return_pct": output(returns[identity] * 100)} for identity in weights]})
    suffix = [Decimal(1)] * (len(steps) + 1)
    for index in range(len(steps) - 1, -1, -1):
        suffix[index] = suffix[index + 1] * (1 + steps[index]["benchmark_return"])
    prefix, totals, industry_totals, output_daily = Decimal(1), defaultdict(Decimal), defaultdict(Decimal), []
    for index, step in enumerate(steps):
        factor = prefix * suffix[index + 1]
        linked = {key: value * factor * 100 for key, value in step["components"].items()}
        for key, value in linked.items():
            totals[key] += value
        for identity, value in step["industry_mix"].items():
            industry_totals[identity] += value * factor * 100
        output_daily.append({"date": step["date"], "prior_close_date": step["prior_close_date"],
            "portfolio_return_pct": output(step["portfolio_return"] * 100), "benchmark_return_pct": output(step["benchmark_return"] * 100),
            "portfolio_equity_weight_pct": output(step["portfolio_equity_weight"] * 100), "benchmark_equity_weight_pct": output(step["benchmark_equity_weight"] * 100),
            "classification_ids": step["classification_ids"], "industries": step["industries"],
            "daily_contributions_pp": {key: output(value * 100) for key, value in step["components"].items()},
            "window_link_factor": output(factor), "window_linked_contributions_pp": {key: output(value) for key, value in linked.items()}})
        prefix *= 1 + step["portfolio_return"]
    excess = (prefix - suffix[0]) * 100
    expected = Decimal(str(arm["risk"]["total_return_pct"])) - Decimal(str(benchmark["total_return_pct"]))
    error = sum(totals.values(), Decimal(0)) - expected
    require(abs(excess - expected) <= TOLERANCE and abs(error) <= TOLERANCE, "多日几何链接与原账本行业超额不一致")
    return {"status": STATUS, "daily": output_daily, "totals_pp": {key: output(totals[key]) for key in COMPONENTS},
            "net_minus_gross_basket_pp": output(expected), "reconciliation_error_pp": output(error),
            "industry_mix_totals_pp": {key: output(value) for key, value in sorted(industry_totals.items())},
            "industry_neutral_alpha_estimated": False, "causal_timing_estimated": False}


def attach(evidence, payload, sessions, ids, arms, comparisons, benchmark):
    policy = evidence["execution"].get(KEY)
    result = {"schema_version": "hengce.quant.industry-attribution.v1", "status": "NOT_CONFIGURED", "arms": {},
              "policy_sha256": digest(policy) if policy is not None else None, "source_authenticity": "DECLARATIONS_ONLY",
              "research_only": True, "formal_allowed": False, "buy_allowed": False, "eligible_for_adoption": False,
              "industry_neutral_alpha_estimated": False, "causal_timing_estimated": False,
              "linked_values_use_entire_window_and_are_not_features": True,
              "limitations": ["NET_RESIDUAL_INCLUDES_INTRADAY_TRADING_TAX_FEES_AND_PRICE_EFFECTS", "GROSS_INDUSTRY_INDEX_VS_NET_ACCOUNT",
                              "NO_CAUSAL_TIMING_OR_SELECTION_ALPHA", "CLASSIFICATIONS_AND_INDEX_SOURCES_NOT_AUTHENTICATED"]}
    if policy is None:
        return result
    validate_policy(policy)
    try:
        weights, classifications, levels, binding_hash = context(evidence, payload, sessions, ids, benchmark, policy["max_rows"])
        result.update(classification_bindings_sha256=binding_hash, source_sha256=digest(payload["industry_benchmark"]))
    except (ValueError, TypeError, KeyError, OverflowError) as error:
        result.update(status="INDUSTRY_ATTRIBUTION_GAPS", issues=[{"code": "ATTRIBUTION_SOURCE_INVALID", "detail": str(error)[:500]}])
    else:
        initial = Decimal(str(evidence["execution"]["portfolio_ledger"]["initial_cash_cny"]))
        for name, arm in arms.items():
            try:
                result["arms"][name] = arm_attribution(arm, benchmark, sessions, initial, weights, classifications, levels)
            except (ValueError, TypeError, KeyError, OverflowError) as error:
                result["arms"][name] = {"status": "INDUSTRY_ATTRIBUTION_GAPS", "issues": [{"code": "ATTRIBUTION_ACCOUNT_INVALID", "detail": str(error)[:500]}]}
        result["status"] = STATUS if result["arms"] and all(row["status"] == STATUS for row in result["arms"].values()) else "INDUSTRY_ATTRIBUTION_GAPS"
    for name, arm in arms.items():
        arm["industry_attribution"] = result["arms"].get(name, {"status": "INDUSTRY_ATTRIBUTION_GAPS", "issues": result.get("issues", [])})
    base = arms["A_BASELINE"]["industry_attribution"]
    for name, comparison in comparisons.items():
        candidate = arms[name]["industry_attribution"]
        ready = base["status"] == candidate["status"] == STATUS
        comparison["industry_attribution_delta_pp"] = ({key: candidate["totals_pp"][key] - base["totals_pp"][key] for key in COMPONENTS} if ready else None)
    return result
