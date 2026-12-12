#!/usr/bin/env python3
"""Bounded, read-only E0 source inventory. Exports dates/metadata, never prices or returns."""

import argparse
import os
import re
from datetime import date, datetime, timedelta, timezone
from decimal import Decimal
from pathlib import Path
from urllib.parse import urlparse

from register_research_protocol import EVIDENCE_SCHEMA, canonical, checksum, day, require

FACTOR_FIELDS = ("trend_weight", "momentum_weight", "volume_weight", "risk_weight", "stability_weight",
                 "fundamental_weight", "buy_score", "hold_score", "sell_score", "reduce_position_pct",
                 "atr_stop_multiplier", "atr_take_profit_multiplier", "max_holding_days", "cooldown_days")


def compare_factor_config(version, config):
    missing = [key for key in FACTOR_FIELDS if version.get(key) is None or config.get(key) is None]
    differences = []
    for key in FACTOR_FIELDS:
        if key not in missing and Decimal(str(version[key])) != Decimal(str(config[key])):
            differences.append(key)
    return {"status": "INCOMPLETE" if missing else "MISMATCH" if differences else "MATCH",
            "missing_fields": missing, "different_fields": differences}


def scoring_code_index(root):
    base = "smart-admin-api-java8-springboot2/sa-admin/src/main/java/net/lab1024/sa/admin/module/business/quant/"
    paths = [base + "decision/service/" + name + ".java" for name in (
        "QuantFactorConfigService", "QuantFactorConfigFingerprint", "QuantDecisionEngine",
        "QuantFundamentalFactorScorer", "QuantCandidateService", "QuantCandidateCrossSectionService",
        "QuantCandidateRankingStabilityEngine")]
    paths.append(base + "market/service/QuantFinancialMetricService.java")
    return {"status": "WORKSPACE_SOURCE_ONLY_NOT_RUNTIME_ATTESTATION",
            "files": {name: checksum((Path(root) / name).read_bytes()) for name in paths}}


def config_connection(path):
    # Optional adapter for the project's existing local YAML; never rewrite it or print credentials.
    import yaml
    root = yaml.safe_load(Path(path).read_text(encoding="utf-8"))

    def resolve(value):
        value = str(value)
        match = re.fullmatch(r"\$\{([^:}]+)(?::([^}]*))?\}", value)
        if match:
            value = os.environ.get(match[1], match[2])
            require(value is not None, "数据库配置环境变量未设置")
        return value

    def find(node):
        if isinstance(node, dict):
            if "url" in node and "username" in node and "password" in node:
                address = resolve(node["url"]).replace("jdbc:p6spy:", "").removeprefix("jdbc:")
                parsed = urlparse(address)
                require(parsed.scheme == "mysql", "仅支持现有MySQL数据源")
                # Explicit local export only. Do not silently access a deployed database.
                require(parsed.hostname in ("127.0.0.1", "localhost", "::1"), "只读草稿导出仅允许本机数据库")
                return dict(host=parsed.hostname, port=parsed.port or 3306, database=parsed.path.lstrip("/"),
                            user=resolve(node["username"]), password=resolve(node["password"]))
            for child in node.values():
                result = find(child)
                if result:
                    return result
        return None

    result = find(root)
    require(result is not None, "未找到本地数据库配置")
    return result


def json_value(value):
    if isinstance(value, (date, datetime)):
        return value.isoformat()
    if isinstance(value, Decimal):
        return str(value)  # Preserve exact strategy parameters.
    if isinstance(value, bytes):
        require(value in (b"\x00", b"\x01"), "存在不支持的二进制业务字段")
        return int.from_bytes(value, "big")  # MySQL BIT(1) flags returned by PyMySQL.
    return value


def safe_rows(rows):
    return [{key: json_value(value) for key, value in row.items()} for row in rows]


def collect(connection, start, cutoff, limit, version_id=None):
    require(1 <= limit <= 20, "单次只允许1～20只标的")
    require(start <= cutoff and (cutoff - start).days <= 2200, "导出日期范围无效或超过2200自然日")

    def query(sql, params=()):
        with connection.cursor() as cursor:
            cursor.execute(sql, params)
            return safe_rows(cursor.fetchall())

    if version_id is None:
        versions = query("SELECT * FROM t_quant_strategy_version WHERE active_flag=1 ORDER BY version_id LIMIT 2")
        require(len(versions) == 1, "活动版本不唯一或缺失，需明确指定版本ID")
    else:
        require(type(version_id) is int and version_id > 0, "版本ID无效")
        versions = query("SELECT * FROM t_quant_strategy_version WHERE version_id=%s", (version_id,))
        require(len(versions) == 1, "指定版本不存在")
    configs = query("SELECT * FROM t_quant_factor_config WHERE config_id=1")
    require(len(configs) == 1, "当前因子配置缺失；不以代码默认值冒充真实配置")
    securities = query("""SELECT security_id, symbol, listing_date AS listed_date, listed_flag, deleted_flag
        FROM t_quant_security WHERE security_type='STOCK'
        ORDER BY security_id LIMIT %s""", (limit,))
    require(bool(securities), "没有可导出的历史证券")
    ids = [row["security_id"] for row in securities]
    slots = ",".join(["%s"] * len(ids))
    statuses = query("""SELECT security_id, effective_start_date, effective_end_date, listed_flag,
        st_flag, reliable_flag, status_source FROM t_quant_security_status_history
        WHERE security_id IN (""" + slots + ") ORDER BY security_id,effective_start_date,status_id", tuple(ids))
    calendar = query("""SELECT trade_date, trading_day_flag, source FROM t_quant_trade_calendar
        WHERE market='CN' AND trade_date BETWEEN %s AND %s ORDER BY trade_date""", (start, cutoff))
    quotes = query("""SELECT security_id,trade_date FROM t_quant_daily_quote
        WHERE security_id IN (""" + slots + """ ) AND adjust_type='forward'
        AND trade_date BETWEEN %s AND %s ORDER BY security_id,trade_date""", tuple(ids) + (start, cutoff))
    sessions = [row["trade_date"] for row in calendar if row["trading_day_flag"] == 1]
    calendar_set = set(sessions)
    pairs = [(row["security_id"], row["trade_date"]) for row in quotes]
    require(len(pairs) == len(set(pairs)), "日期索引包含重复日K，拒绝导出可用样本")
    version = versions[0]
    config_comparison = compare_factor_config(version, configs[0])
    common = {"schema_version": EVIDENCE_SCHEMA, "source": "LOCAL_MYSQL_READ_ONLY_INVENTORY"}
    counts = {identity: sum(1 for row in quotes if row["security_id"] == identity) for identity in ids}
    # Preserve current/listed flags as metadata; never treat unknown delisting dates as reliable nulls.
    return {
        "baseline.json": dict(common, version=str(version["version_id"]), parameters=version,
                              scope="STRATEGY_VERSION_ROW_ONLY_REQUIRES_SCORING_CONFIG_AUDIT"),
        "factor-config.json": dict(common, parameters=configs[0], version_comparison=config_comparison,
                                   scope="PERSISTED_CONFIG_NOT_RUNTIME_CACHE"),
        "universe-draft.json": dict(common, population_policy="HISTORICAL_INCLUDING_DELISTED",
                                    selection_rule="FIRST_IDS_IN_RETAINED_MASTER_NO_CURRENT_LISTING_FILTER",
                                    securities=securities, status_history=statuses,
                                    delisting_dates_reviewed=False),
        "calendar.json": dict(common, sessions=sessions, raw_calendar=calendar),
        "quote-date-index.json": dict(common, adjust_type="forward", start=start.isoformat(),
                                      data_cutoff=cutoff.isoformat(), rows=quotes),
        "audit.json": {
            "status": "DRAFT_NOT_REGISTERED", "security_count": len(ids), "quote_date_count": len(quotes),
            "calendar_session_count": len(sessions), "status_history_count": len(statuses),
            "dates_per_security": counts,
            "quote_dates_outside_calendar": sum(row["trade_date"] not in calendar_set for row in quotes),
            "baseline_version": str(version["version_id"]),
            "version_factor_comparison": config_comparison,
            "blockers": ["策略表快照尚未覆盖全部评分配置，需基线审计",
                         "有限候选草稿不代表行业均衡或全市场样本",
                         "退市日期与可靠状态区间需审核，不能从当前listed_flag推断历史",
                         "尚未选择共同观察日/未使用留出区，未冻结四组方法与成交约束",
                         "未审核日K质量与复权历史，不代表可交易、可训练或已验证"],
        },
    }


def write_inventory(documents, target):
    target = Path(target)
    target.mkdir(parents=True, exist_ok=False)
    hashes = {}
    for name, document in documents.items():
        data = (canonical(document) + "\n").encode("utf-8")
        with (target / name).open("xb") as stream:
            stream.write(data)
        hashes[name] = checksum(data)
    with (target / "manifest.json").open("x", encoding="utf-8") as stream:
        stream.write(canonical({"status": "DRAFT_NOT_REGISTERED", "files": hashes,
                                "exported_at_utc": datetime.now(timezone.utc).isoformat()}))


def main():
    parser = argparse.ArgumentParser(description="E0本地只读有界清单导出，不读价格/收益，不登记正式实验")
    parser.add_argument("--local-config", required=True)
    parser.add_argument("--start", default="2022-01-01")
    parser.add_argument("--cutoff", required=True)
    parser.add_argument("--limit", type=int, default=10)
    parser.add_argument("--version-id", type=int)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    connection = None
    try:
        import pymysql
        start, cutoff = day(args.start), day(args.cutoff)
        require(cutoff < datetime.now(timezone(timedelta(hours=8))).date(), "导出截止日必须早于今天")
        require(not Path(args.output).exists(), "输出目录已存在，拒绝覆盖")
        connection = pymysql.connect(**config_connection(args.local_config), charset="utf8mb4",
                                     cursorclass=pymysql.cursors.DictCursor, connect_timeout=5,
                                     read_timeout=30, write_timeout=10, autocommit=False)
        with connection.cursor() as cursor:
            cursor.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ")
            cursor.execute("START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY")
        documents = collect(connection, start, cutoff, args.limit, args.version_id)
        connection.rollback()
        documents["scoring-code-index.json"] = scoring_code_index(Path(__file__).resolve().parents[2])
        write_inventory(documents, args.output)
        print("只读草稿导出完成；未登记真实协议：" + str(Path(args.output)))
        print(canonical(documents["audit.json"]))
    except Exception as error:
        # Drivers/config parsers can embed credentials in their exception details.
        parser.exit(2, "只读导出未完成（" + type(error).__name__ + "）；请核对配置、表结构和参数，不输出连接详情。\n")
    finally:
        if connection is not None:
            connection.close()


if __name__ == "__main__":
    main()
