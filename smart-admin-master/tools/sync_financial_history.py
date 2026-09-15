"""Backfill point-in-time financial metrics through the local AKShare service."""

from __future__ import annotations

import argparse
import json
import subprocess
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional

import requests


ROOT = Path(__file__).resolve().parents[1]
MYSQL = ROOT / "backup" / "mysql-upgrade" / "mysql-8.0.44" / "bin" / "mysql.exe"
API_URL = "http://127.0.0.1:18081/api/insight/company/{symbol}"
REPORT_START = "20220630"
REPORT_END = "20260630"
METRIC_NAMES = {
    "roePct": "净资产收益率(ROE)",
    "revenueGrowthPct": "营业总收入增长率",
    "netProfitGrowthPct": "归属母公司净利润增长率",
    "grossMarginPct": "毛利率",
    "netMarginPct": "销售净利率",
    "debtRatioPct": "资产负债率",
    "operatingCashRevenueRatio": "经营活动净现金/销售收入",
}


def mysql_args() -> List[str]:
    return [
        str(MYSQL),
        "--host=127.0.0.1",
        "--port=3306",
        "--user=root",
        "--password=root",
        "--default-character-set=utf8mb4",
        "-N",
        "smart_admin_v3",
    ]


def mysql_query(sql: str) -> str:
    completed = subprocess.run(
        mysql_args(),
        check=True,
        capture_output=True,
        text=True,
        encoding="utf-8",
        input=sql,
    )
    return completed.stdout


def pending_securities(limit: int) -> List[Dict[str, Any]]:
    suffix = f" LIMIT {limit}" if limit > 0 else ""
    sql = f"""
SELECT s.security_id,s.symbol FROM t_quant_security s
LEFT JOIN (
  SELECT security_id,COUNT(DISTINCT report_date) period_count
  FROM t_quant_financial_metric
  WHERE provider='AKSHARE' AND report_date BETWEEN '2022-06-30' AND '2026-06-30'
  AND ((roe_pct IS NOT NULL)+(revenue_growth_pct IS NOT NULL)+
       (net_profit_growth_pct IS NOT NULL)+(gross_margin_pct IS NOT NULL)+
       (net_margin_pct IS NOT NULL)+(debt_ratio_pct IS NOT NULL)+
       (operating_cash_revenue_ratio IS NOT NULL))>=2
  GROUP BY security_id
) f ON f.security_id=s.security_id
WHERE s.security_type='STOCK' AND s.listed_flag=1 AND s.deleted_flag=0
AND COALESCE(f.period_count,0)<LEAST(12,GREATEST(1,
    TIMESTAMPDIFF(MONTH,GREATEST(COALESCE(s.listing_date,'2022-06-30'),'2022-06-30'),'2026-06-30') DIV 3))
ORDER BY s.security_id{suffix}
"""
    rows = []
    for line in mysql_query(sql).splitlines():
        parts = line.split("\t")
        if len(parts) == 2:
            rows.append({"securityId": int(parts[0]), "symbol": parts[1]})
    return rows


def number(value: Any) -> Optional[float]:
    if value is None or isinstance(value, bool):
        return None
    text = str(value).replace(",", "").replace("%", "").strip()
    if not text or text.lower() in {"nan", "none", "null", "--", "-"}:
        return None
    try:
        return float(text)
    except ValueError:
        return None


def parse_metrics(security_id: int, payload: Dict[str, Any]) -> List[Dict[str, Any]]:
    section = next(
        (item for item in payload.get("sections", []) if item.get("key") == "financial"),
        None,
    )
    if not section or section.get("status") != "AVAILABLE":
        return []
    named_rows: Dict[str, Dict[str, Any]] = {}
    periods = set()
    for row in section.get("rows", []):
        name = str(row.get("指标") or "").strip()
        if name and (name not in named_rows or row.get("选项") == "常用指标"):
            named_rows[name] = row
        periods.update(
            key for key in row if len(key) == 8 and key.isdigit()
            and REPORT_START <= key <= REPORT_END
        )
    records = []
    for period in sorted(periods):
        item: Dict[str, Any] = {"securityId": security_id, "reportDate": period}
        for field, metric_name in METRIC_NAMES.items():
            item[field] = number(named_rows.get(metric_name, {}).get(period))
        if sum(item[field] is not None for field in METRIC_NAMES) >= 2:
            records.append(item)
    return records


def fetch_one(item: Dict[str, Any]) -> Dict[str, Any]:
    last_error = ""
    for attempt in range(2):
        try:
            response = requests.get(
                API_URL.format(symbol=item["symbol"]),
                params={"view": "financial", "limit": 200, "forceRefresh": "true"},
                timeout=90,
            )
            response.raise_for_status()
            records = parse_metrics(item["securityId"], response.json())
            if records:
                return {"symbol": item["symbol"], "records": records, "error": None}
            last_error = "未返回至少两项有效指标的历史报告期"
        except Exception as exc:  # noqa: BLE001 - preserve per-symbol failure and continue.
            last_error = str(exc)[:300]
        if attempt == 0:
            time.sleep(1.0)
    return {"symbol": item["symbol"], "records": [], "error": last_error}


def chunks(values: List[Dict[str, Any]], size: int) -> Iterable[List[Dict[str, Any]]]:
    for index in range(0, len(values), size):
        yield values[index:index + size]


def persist(records: List[Dict[str, Any]]) -> int:
    if not records:
        return 0
    payload = json.dumps(records, ensure_ascii=False, separators=(",", ":")).replace("'", "''")
    fields = ",".join(METRIC_NAMES)
    columns = ",".join(
        f"{field} DECIMAL(24,8) PATH '$.{field}' NULL ON ERROR" for field in METRIC_NAMES
    )
    updates = ",".join(f"{snake(field)}=VALUES({snake(field)})" for field in METRIC_NAMES)
    select_metrics = ",".join(f"j.{field}" for field in METRIC_NAMES)
    sql = f"""
INSERT INTO t_quant_financial_metric
(security_id,report_date,disclosure_date,roe_pct,revenue_growth_pct,net_profit_growth_pct,
 gross_margin_pct,net_margin_pct,debt_ratio_pct,operating_cash_revenue_ratio,
 industry_name,provider,source_fetched_at,update_time)
SELECT j.securityId,STR_TO_DATE(j.reportDate,'%Y%m%d'),COALESCE(d.disclosure_date,CURDATE()),
       {select_metrics},s.industry_name,'AKSHARE',NOW(),NOW()
FROM JSON_TABLE('{payload}','$[*]' COLUMNS(
 securityId BIGINT PATH '$.securityId',reportDate CHAR(8) PATH '$.reportDate',{columns}
)) j
INNER JOIN t_quant_security s ON s.security_id=j.securityId
LEFT JOIN t_quant_financial_disclosure d ON d.security_id=j.securityId
 AND d.report_date=STR_TO_DATE(j.reportDate,'%Y%m%d') AND d.provider='CNINFO'
ON DUPLICATE KEY UPDATE {updates},industry_name=VALUES(industry_name),
 source_fetched_at=VALUES(source_fetched_at),update_time=VALUES(update_time)
"""
    mysql_query(sql)
    return len(records)


def snake(name: str) -> str:
    result = []
    for char in name:
        if char.isupper():
            result.extend(("_", char.lower()))
        else:
            result.append(char)
    return "".join(result)


def reconcile() -> None:
    mysql_query("""
INSERT IGNORE INTO t_quant_financial_metric
(security_id,report_date,disclosure_date,roe_pct,revenue_growth_pct,net_profit_growth_pct,
 gross_margin_pct,net_margin_pct,debt_ratio_pct,operating_cash_revenue_ratio,industry_name,
 provider,source_fetched_at,update_time)
SELECT f.security_id,f.report_date,d.disclosure_date,f.roe_pct,f.revenue_growth_pct,
 f.net_profit_growth_pct,f.gross_margin_pct,f.net_margin_pct,f.debt_ratio_pct,
 f.operating_cash_revenue_ratio,f.industry_name,f.provider,f.source_fetched_at,NOW()
FROM t_quant_financial_metric f INNER JOIN t_quant_financial_disclosure d
 ON d.security_id=f.security_id AND d.report_date=f.report_date AND d.provider='CNINFO'
WHERE f.provider='AKSHARE' AND f.disclosure_date<>d.disclosure_date;
DELETE f FROM t_quant_financial_metric f INNER JOIN t_quant_financial_disclosure d
 ON d.security_id=f.security_id AND d.report_date=f.report_date AND d.provider='CNINFO'
WHERE f.provider='AKSHARE' AND f.disclosure_date<>d.disclosure_date;
""")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--workers", type=int, default=3)
    parser.add_argument("--limit", type=int, default=0)
    args = parser.parse_args()
    pending = pending_securities(max(0, args.limit))
    print(f"pending={len(pending)} workers={max(1, min(6, args.workers))}", flush=True)
    succeeded = failed = record_count = 0
    buffer: List[Dict[str, Any]] = []
    with ThreadPoolExecutor(max_workers=max(1, min(6, args.workers))) as executor:
        futures = {executor.submit(fetch_one, item): item for item in pending}
        for index, future in enumerate(as_completed(futures), 1):
            result = future.result()
            if result["records"]:
                succeeded += 1
                buffer.extend(result["records"])
            else:
                failed += 1
                print(f"failed symbol={result['symbol']} reason={result['error']}", flush=True)
            if len(buffer) >= 100:
                record_count += persist(buffer)
                buffer.clear()
            if index % 50 == 0 or index == len(pending):
                print(
                    f"progress={index}/{len(pending)} success={succeeded} "
                    f"failed={failed} records={record_count + len(buffer)}",
                    flush=True,
                )
    record_count += persist(buffer)
    reconcile()
    print(
        f"completed success={succeeded} failed={failed} records={record_count}",
        flush=True,
    )
    return 0 if failed == 0 else 2


if __name__ == "__main__":
    raise SystemExit(main())
