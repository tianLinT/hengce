import unittest
from datetime import date, timedelta
from unittest.mock import patch

import pandas as pd

from app.security_sync_service import SecuritySyncDataError, SecuritySyncDataService
from app.market_service import normalize_symbol


class SecuritySyncDataServiceTest(unittest.TestCase):
    def test_market_cap_snapshot_uses_only_effective_shares_and_raw_close(self):
        daily = [
            {"tradeDate": "2024-01-02", "closePrice": 10},
            {"tradeDate": "2024-01-05", "closePrice": 11},
            {"tradeDate": "2024-01-09", "closePrice": 12},
        ]
        shares = pd.DataFrame([
            {"变动日期": "2024-01-03", "总股本": 100, "已上市流通A股": 80},
            {"变动日期": "2024-01-08", "总股本": 120, "已上市流通A股": 90},
        ])

        items = SecuritySyncDataService._merge_market_cap_snapshots(daily, shares)

        self.assertEqual(2, len(items))
        self.assertEqual("2024-01-03", items[0]["shareEffectiveDate"])
        self.assertEqual(1100, items[0]["totalMarketValue"])
        self.assertEqual("2024-01-08", items[1]["shareEffectiveDate"])
        self.assertEqual(1080, items[1]["floatMarketValue"])
        self.assertEqual("RAW", items[1]["priceBasis"])

    def test_market_cap_snapshot_marks_missing_float_shares_unreliable(self):
        daily = [{"tradeDate": "2024-01-05", "closePrice": 11}]
        shares = pd.DataFrame([
            {"变动日期": "2024-01-03", "总股本": 100},
        ])

        items = SecuritySyncDataService._merge_market_cap_snapshots(daily, shares)

        self.assertEqual(1, len(items))
        self.assertFalse(items[0]["reliableFlag"])
        self.assertIsNone(items[0]["floatMarketValue"])

    def test_market_cap_snapshot_accepts_akshare_mojibake_columns_by_position(self):
        daily = [{"tradeDate": "2024-01-05", "closePrice": 11}]
        shares = pd.DataFrame([
            ["2024-01-03", 100, None, None, None, None, 90, 80, "reason"],
        ], columns=[f"broken_{index}" for index in range(9)])

        items = SecuritySyncDataService._merge_market_cap_snapshots(daily, shares)

        self.assertEqual(1, len(items))
        self.assertEqual(880, items[0]["floatMarketValue"])
        self.assertTrue(items[0]["reliableFlag"])

    def test_concept_symbol_accepts_independent_board_code(self):
        self.assertEqual(
            "CONCEPT.BK0877",
            SecuritySyncDataService._normalize_concept_symbol("CONCEPT.BK0877"),
        )
        with self.assertRaises(SecuritySyncDataError):
            SecuritySyncDataService._normalize_concept_symbol("600000.SH")

    def test_concept_catalog_and_constituents_are_normalized(self):
        service = SecuritySyncDataService()
        catalog = pd.DataFrame([
            {"板块代码": "BK0877", "板块名称": "PCB", "最新价": 123.4, "涨跌幅": 1.2},
        ])
        constituents = pd.DataFrame([
            {"代码": "000001", "名称": "平安银行", "最新价": 10.2, "涨跌幅": 0.3},
        ])
        with patch.object(service, "_with_retries", side_effect=[catalog, constituents]), \
                patch.object(service, "_throttle"):
            result = service._load_concepts()
            self.assertEqual("BK0877", result["items"][0]["sectorCode"])
            result = service._load_concept_constituents("BK0877", "PCB")
        self.assertEqual("000001.SZ", result["items"][0]["symbol"])
        self.assertEqual("PCB", result["conceptName"])

    def test_concept_failures_are_reported_as_data_source_errors(self):
        service = SecuritySyncDataService()
        with patch.object(service, "_with_retries", side_effect=ConnectionError("proxy down")), \
                patch.object(service, "_throttle"):
            with self.assertRaisesRegex(SecuritySyncDataError, "概念板块目录读取失败"):
                service._load_concepts()
            with self.assertRaisesRegex(SecuritySyncDataError, "PCB概念成分读取失败"):
                service._load_concept_constituents("BK0877", "PCB")

    def test_concept_daily_uses_unadjusted_board_history(self):
        service = SecuritySyncDataService()
        catalog = {"items": [{"sectorCode": "BK0877", "sectorName": "PCB"}]}
        frame = pd.DataFrame([
            {"日期": "2026-10-13", "开盘": 100, "收盘": 102, "最高": 103,
             "最低": 99, "成交量": 1000, "成交额": 200000},
        ])
        with patch.object(service, "concepts", return_value=catalog), \
                patch.object(service, "_with_retries", return_value=frame), \
                patch.object(service, "_throttle"):
            result = service._load_concept_daily("CONCEPT.BK0877", 60, "forward")
        self.assertEqual("CONCEPT", result["securityType"])
        self.assertEqual("none", result["adjustType"])
        self.assertEqual(1, len(result["items"]))

    def test_daily_routes_concept_symbols_to_concept_loader(self):
        service = SecuritySyncDataService()
        expected = {"items": [{"tradeDate": "2026-10-13"}]}
        with patch.object(service, "_cached", return_value=expected) as cached:
            result = service.daily("CONCEPT.BK0877", "CONCEPT", 60, "forward")
        self.assertEqual(expected, result)
        self.assertEqual("CONCEPT.BK0877", cached.call_args.kwargs["key"].split(":")[1])

    def test_financial_disclosures_keep_only_actual_dates(self):
        frame = pd.DataFrame(
            [
                ["000001", "平安银行", "2026-03-01", None, None, None, "2026-03-21"],
                ["600000", "浦发银行", "2026-03-02", None, None, None, None],
            ],
            columns=["代码", "简称", "首次预约", "初次变更", "二次变更", "三次变更", "实际披露"],
        )

        items = SecuritySyncDataService._normalize_financial_disclosures(
            frame, date(2025, 12, 31)
        )

        self.assertEqual(1, len(items))
        self.assertEqual("000001", items[0]["code"])
        self.assertEqual("2025-12-31", items[0]["reportDate"])
        self.assertEqual("2026-03-21", items[0]["disclosureDate"])

    def test_financial_disclosures_reject_non_quarter_end(self):
        with self.assertRaises(SecuritySyncDataError):
            SecuritySyncDataService._parse_financial_report_date("2025-12-30")

    def test_whole_market_financial_metrics_use_stable_positions_when_headers_are_mojibake(self):
        frame = pd.DataFrame(
            [[1, "000001", "平安银行", 1.2, 1000, 8.5, 1.0, 120, 12.0, 2.0,
              15.0, 10.5, 0.6, 35.0, "银行", "2026-10-30"]],
            columns=[f"broken_{index}" for index in range(16)],
        )

        items = SecuritySyncDataService._normalize_financial_metrics(
            frame, date(2026, 9, 30)
        )

        self.assertEqual(1, len(items))
        self.assertEqual("000001", items[0]["code"])
        self.assertEqual(10.5, items[0]["roePct"])
        self.assertEqual(8.5, items[0]["revenueGrowthPct"])
        self.assertEqual(12.0, items[0]["netProfitGrowthPct"])
        self.assertEqual(35.0, items[0]["grossMarginPct"])
        self.assertEqual(12.0, items[0]["netMarginPct"])

    def test_whole_market_financial_metrics_require_two_standard_fields(self):
        frame = pd.DataFrame(
            [[1, "000001", "平安银行", None, None, None, None, None, None, None,
              None, 10.5, None, None, "银行", "2026-10-30"]],
            columns=[f"broken_{index}" for index in range(16)],
        )

        self.assertEqual([], SecuritySyncDataService._normalize_financial_metrics(
            frame, date(2026, 9, 30)
        ))

    def test_status_windows_keep_each_stock_inside_its_real_lifecycle(self):
        windows = SecuritySyncDataService._parse_status_windows(
            ["600000.SH", "688001.SH"],
            date(2022, 1, 1),
            date(2026, 1, 1),
            ["688001.SH~2024-03-08~2026-01-01"],
        )

        self.assertEqual((date(2022, 1, 1), date(2026, 1, 1)), windows["600000.SH"])
        self.assertEqual((date(2024, 3, 8), date(2026, 1, 1)), windows["688001.SH"])

    def test_status_windows_reject_dates_outside_batch(self):
        with self.assertRaisesRegex(SecuritySyncDataError, "批次日期范围"):
            SecuritySyncDataService._parse_status_windows(
                ["688001.SH"],
                date(2022, 1, 1),
                date(2026, 1, 1),
                ["688001.SH~2021-12-31~2026-01-01"],
            )

    def test_legacy_pipe_status_window_remains_compatible(self):
        windows = SecuritySyncDataService._parse_status_windows(
            ["688001.SH"], date(2022, 1, 1), date(2026, 1, 1),
            ["688001.SH|2024-03-08|2026-01-01"],
        )

        self.assertEqual((date(2024, 3, 8), date(2026, 1, 1)), windows["688001.SH"])

    def test_double_encoded_legacy_status_window_remains_compatible(self):
        windows = SecuritySyncDataService._parse_status_windows(
            ["688001.SH"], date(2022, 1, 1), date(2026, 1, 1),
            ["688001.SH%7C2024-03-08%7C2026-01-01"],
        )

        self.assertEqual((date(2024, 3, 8), date(2026, 1, 1)), windows["688001.SH"])

    def test_bare_920_code_is_normalized_as_beijing_stock(self):
        self.assertEqual(("920000", "920000.BJ"), normalize_symbol("920000"))

    def test_baostock_status_rows_are_compressed_by_state_changes(self):
        frame = pd.DataFrame(
            [
                {"date": "2022-01-04", "isST": "0"},
                {"date": "2022-01-05", "isST": "0"},
                {"date": "2022-01-06", "isST": "1"},
                {"date": "2022-01-10", "isST": "1"},
                {"date": "2022-01-11", "isST": "0"},
            ]
        )

        result = SecuritySyncDataService._normalize_baostock_status_segments(frame)

        self.assertEqual(3, len(result))
        self.assertEqual("2022-01-04", result[0]["effectiveStartDate"])
        self.assertEqual("2022-01-05", result[0]["effectiveEndDate"])
        self.assertFalse(result[0]["stFlag"])
        self.assertEqual("2022-01-06", result[1]["effectiveStartDate"])
        self.assertEqual("2022-01-10", result[1]["effectiveEndDate"])
        self.assertTrue(result[1]["stFlag"])
        self.assertEqual("2022-01-11", result[2]["effectiveEndDate"])

    def test_baostock_status_batch_keeps_other_symbols_after_one_failure(self):
        class LoginResult:
            error_code = "0"
            error_msg = ""

        service = SecuritySyncDataService()
        with patch("app.security_sync_service.bs.login", return_value=LoginResult()), patch(
            "app.security_sync_service.bs.logout"
        ), patch.object(
            service,
            "_query_baostock_status_history",
            side_effect=[
                {"symbol": "600000.SH", "segments": [{"stFlag": False}], "error": None},
                SecuritySyncDataError("无覆盖"),
                {"symbol": "000001.SZ", "segments": [{"stFlag": False}], "error": None},
            ],
        ):
            result = service._load_baostock_status_histories(
                ["600000.SH", "430001.BJ", "000001.SZ"],
                date(2022, 1, 1),
                date(2022, 12, 31),
            )

        self.assertEqual(2, result["succeededCount"])
        self.assertEqual(1, result["failedCount"])
        self.assertEqual("430001.BJ", result["items"][1]["symbol"])
        self.assertIn("无覆盖", result["items"][1]["error"])

    def test_szse_name_changes_build_reliable_st_periods(self):
        frame = pd.DataFrame([
            ["2018-06-15", "000503", "海虹控股", "ST 海 虹"],
            ["2020-03-21", "000503", "ST 海 虹", "海虹控股"],
            ["2024-05-06", "000503", "海虹控股", "*ST海虹"],
        ], columns=["变更日期", "证券代码", "变更前简称", "变更后简称"])
        events = SecuritySyncDataService._normalize_szse_name_change_events(frame)

        result = SecuritySyncDataService._query_szse_name_status_history(
            "000503.SZ", events, date(2019, 1, 1), date(2025, 1, 1)
        )

        self.assertEqual(3, len(result["segments"]))
        self.assertTrue(result["segments"][0]["stFlag"])
        self.assertEqual("2020-03-20", result["segments"][0]["effectiveEndDate"])
        self.assertFalse(result["segments"][1]["stFlag"])
        self.assertEqual("2024-05-06", result["segments"][2]["effectiveStartDate"])
        self.assertTrue(result["segments"][2]["stFlag"])

    def test_szse_name_change_fallback_keeps_unsupported_market_as_failure(self):
        login = type("LoginResult", (), {"error_code": "1001", "error_msg": "blocked"})()
        events = {"000001": [{
            "date": date(2012, 8, 2),
            "previousName": "深发展Ａ",
            "nextName": "平安银行",
        }]}
        service = SecuritySyncDataService()
        with patch("app.security_sync_service.bs.login", return_value=login), patch.object(
            service, "_get_szse_name_change_events", return_value=events
        ):
            result = service._load_baostock_status_histories(
                ["000001.SZ", "430001.BJ"], date(2022, 1, 1), date(2022, 12, 31)
            )

        self.assertEqual("EXCHANGE", result["provider"])
        self.assertEqual(1, result["succeededCount"])
        self.assertEqual(1, result["failedCount"])
        self.assertEqual("SZSE", result["items"][0]["provider"])
        self.assertFalse(result["items"][0]["segments"][0]["stFlag"])
        self.assertIn("北交所", result["items"][1]["error"])

    def test_baostock_login_failure_opens_circuit_for_following_batches(self):
        login = type("LoginResult", (), {"error_code": "1001", "error_msg": "blocked"})()
        events = {"000001": [{
            "date": date(2012, 8, 2),
            "previousName": "深发展Ａ",
            "nextName": "平安银行",
        }]}
        service = SecuritySyncDataService()
        with patch("app.security_sync_service.bs.login", return_value=login) as baostock_login, patch.object(
            service, "_get_szse_name_change_events", return_value=events
        ):
            first = service._load_baostock_status_histories(
                ["000001.SZ"], date(2022, 1, 1), date(2022, 12, 31)
            )
            second = service._load_baostock_status_histories(
                ["000001.SZ"], date(2022, 1, 1), date(2022, 12, 31)
            )

        self.assertEqual(1, baostock_login.call_count)
        self.assertEqual("EXCHANGE", first["provider"])
        self.assertEqual("EXCHANGE", second["provider"])
        self.assertEqual("SZSE", first["items"][0]["provider"])
        self.assertIn("5分钟熔断", second["warnings"][0])

    def test_sse_status_event_title_only_accepts_effective_changes(self):
        accepted = SecuritySyncDataService._is_sse_status_event_title

        self.assertTrue(accepted("关于实施退市风险警示的公告"))
        self.assertTrue(accepted("关于撤销其他风险警示的公告"))
        self.assertFalse(accepted("关于可能被实施退市风险警示的提示公告"))
        self.assertFalse(accepted("关于申请撤销风险警示的公告"))
        self.assertFalse(accepted("申请撤销风险警示事项的进展公告"))

    def test_sse_risk_events_expand_pages_filter_attachments_and_deduplicate(self):
        service = SecuritySyncDataService()
        first_page = {
            "result": [[
                {"SECURITY_CODE": "600234", "SSEDATE": 20240429,
                 "TITLE": "关于实施退市风险警示的公告", "URL": "/a.pdf", "ORG_FILE_TYPE": "0"},
                {"SECURITY_CODE": "600234", "SSEDATE": "2024-04-29",
                 "TITLE": "关于实施退市风险警示的公告", "URL": "/a.pdf", "ORG_FILE_TYPE": "0"},
                {"SECURITY_CODE": "600234", "SSEDATE": "2024-04-29",
                 "TITLE": "关于实施退市风险警示的附件", "URL": "/attachment.pdf", "ORG_FILE_TYPE": "1"},
            ]],
            "pageHelp": {"pageCount": 2},
        }
        second_page = {
            "result": [{"SECURITY_CODE": "600234", "SSEDATE": "2024-05-06",
                        "TITLE": "关于申请撤销退市风险警示的公告", "URL": "/b.pdf", "ORG_FILE_TYPE": 0}],
            "pageHelp": {"pageCount": 2},
        }
        with patch.object(service, "_request_sse_json", side_effect=[first_page, second_page]):
            with patch.object(service, "_throttle"):
                result = service._get_sse_risk_events(date(2024, 5, 1), date(2024, 5, 2))

        self.assertEqual(1, len(result["600234"]))
        self.assertEqual(date(2024, 4, 29), result["600234"][0]["date"])

    def test_sse_no_event_still_builds_one_official_status_segment(self):
        service = SecuritySyncDataService()
        with patch.object(service, "_find_sse_name_observation", side_effect=[
            {"date": date(2024, 1, 2), "name": "浦发银行"},
            {"date": date(2024, 12, 31), "name": "浦发银行"},
        ]):
            result = service._query_sse_name_status_history(
                "600000.SH", {}, date(2024, 1, 1), date(2024, 12, 31)
            )

        self.assertEqual(1, len(result["segments"]))
        self.assertFalse(result["segments"][0]["stFlag"])
        self.assertEqual("2024-01-02", result["firstObservationDate"])
        self.assertEqual("2024-12-31", result["lastObservationDate"])

    def test_sse_event_uses_daily_name_change_as_effective_boundary(self):
        service = SecuritySyncDataService()
        event = {"date": date(2024, 4, 29), "title": "关于实施退市风险警示的公告", "url": "/a.pdf"}
        with patch.object(service, "_find_sse_name_observation", side_effect=[
            {"date": date(2024, 1, 2), "name": "科新发展"},
            {"date": date(2024, 12, 31), "name": "*ST科新"},
        ]), patch.object(service, "_find_sse_status_change", return_value={
            "date": date(2024, 4, 30), "name": "*ST科新"
        }):
            result = service._query_sse_name_status_history(
                "600234.SH", {"600234": [event]}, date(2024, 1, 1), date(2024, 12, 31)
            )

        self.assertEqual(2, len(result["segments"]))
        self.assertEqual("2024-04-29", result["segments"][0]["effectiveEndDate"])
        self.assertEqual("2024-04-30", result["segments"][1]["effectiveStartDate"])
        self.assertTrue(result["segments"][1]["stFlag"])

    def test_exchange_fallback_keeps_item_provider_for_mixed_markets(self):
        service = SecuritySyncDataService()
        segment = [{"effectiveStartDate": "2024-01-02", "effectiveEndDate": "2024-12-31",
                    "listedFlag": True, "stFlag": False}]
        with patch.object(service, "_get_szse_name_change_events", return_value={"000001": [{}]}), \
                patch.object(service, "_get_sse_risk_events", return_value={}), \
                patch.object(service, "_query_szse_name_status_history", return_value={
                    "symbol": "000001.SZ", "segments": segment, "error": None
                }), patch.object(service, "_query_sse_name_status_history", return_value={
                    "symbol": "600000.SH", "segments": segment, "error": None
                }):
            result = service._load_exchange_status_histories(
                ["000001.SZ", "600000.SH"], date(2024, 1, 1), date(2024, 12, 31), "fallback"
            )

        self.assertEqual("EXCHANGE", result["provider"])
        self.assertEqual(["SZSE", "SSE"], [item["provider"] for item in result["items"]])
        self.assertEqual(2, result["succeededCount"])

    def test_exchange_fallback_uses_per_symbol_listing_and_exit_boundaries(self):
        service = SecuritySyncDataService()
        segment = [{"effectiveStartDate": "2024-03-08", "effectiveEndDate": "2025-06-30",
                    "listedFlag": True, "stFlag": False}]
        windows = {"688001.SH": (date(2024, 3, 8), date(2025, 6, 30))}
        with patch.object(service, "_get_sse_risk_events", return_value={}) as events, \
                patch.object(service, "_query_sse_name_status_history", return_value={
                    "symbol": "688001.SH", "segments": segment, "error": None
                }) as query:
            result = service._load_exchange_status_histories(
                ["688001.SH"], date(2022, 1, 1), date(2026, 1, 1), "fallback", windows
            )

        events.assert_called_once_with(date(2024, 3, 8), date(2025, 6, 30))
        query.assert_called_once_with(
            "688001.SH", {}, date(2024, 3, 8), date(2025, 6, 30)
        )
        self.assertEqual(1, result["succeededCount"])

    def test_partial_baostock_failure_is_recovered_by_exchange(self):
        class LoginResult:
            error_code = "0"
            error_msg = ""

        service = SecuritySyncDataService()
        successful = {
            "symbol": "600000.SH", "provider": "BaoStock",
            "segments": [{"stFlag": False}], "error": None,
        }
        failed = {"symbol": "688001.SH", "segments": [], "error": "no rows"}
        recovered = {
            "provider": "EXCHANGE", "warnings": [],
            "items": [{
                "symbol": "688001.SH", "provider": "SSE",
                "segments": [{"stFlag": False}], "error": None,
            }],
        }
        with patch("app.security_sync_service.bs.login", return_value=LoginResult()), \
                patch("app.security_sync_service.bs.logout"), \
                patch.object(service, "_query_baostock_status_history",
                             side_effect=[successful, failed]), \
                patch.object(service, "_load_exchange_status_histories",
                             return_value=recovered) as fallback:
            result = service._load_baostock_status_histories(
                ["600000.SH", "688001.SH"], date(2022, 1, 1), date(2026, 1, 1)
            )

        self.assertEqual(2, result["succeededCount"])
        self.assertEqual("SSE", result["items"][1]["provider"])
        fallback.assert_called_once()

    def test_sse_history_rejects_missing_boundary_observation(self):
        service = SecuritySyncDataService()
        with patch.object(service, "_find_sse_name_observation", side_effect=[None, None]):
            with self.assertRaisesRegex(SecuritySyncDataError, "边界"):
                service._query_sse_name_status_history(
                    "600000.SH", {}, date(2024, 1, 1), date(2024, 12, 31)
                )

    def test_szse_name_change_chain_gap_is_rejected(self):
        events = {"000005": [
            {"date": date(2021, 5, 6), "previousName": "世纪星源", "nextName": "ST星源"},
            {"date": date(2022, 5, 6), "previousName": "其他名称", "nextName": "*ST星源"},
        ]}
        with self.assertRaisesRegex(SecuritySyncDataError, "不连续"):
            SecuritySyncDataService._query_szse_name_status_history(
                "000005.SZ", events, date(2022, 1, 1), date(2023, 1, 1)
            )

    def test_baostock_industries_normalizes_snapshot_and_quality_counts(self):
        class Result:
            error_code = "0"
            error_msg = ""
            fields = ["updateDate", "code", "code_name", "industry", "industryClassification"]

            def __init__(self):
                self.rows = iter([
                    ["2026-08-28", "sh.600519", "贵州茅台", "白酒", "证监会行业分类"],
                    ["2026-08-28", "sz.000001", "平安银行", "银行", "证监会行业分类"],
                    ["2026-08-28", "sz.000002", "万科A", "其它", "证监会行业分类"],
                ])
                self.current = None

            def next(self):
                try:
                    self.current = next(self.rows)
                    return True
                except StopIteration:
                    return False

            def get_row_data(self):
                return self.current

        login = type("LoginResult", (), {"error_code": "0", "error_msg": ""})()
        service = SecuritySyncDataService()
        with patch("app.security_sync_service.bs.login", return_value=login):
            with patch("app.security_sync_service.bs.query_stock_industry", return_value=Result()) as query:
                with patch("app.security_sync_service.bs.logout"):
                    items = service._load_baostock_industry_items("2026-08-28")

        self.assertEqual(2, len(items))
        self.assertEqual({"000001.SZ", "600519.SH"}, {item["symbol"] for item in items})
        query.assert_called_once_with(date="2026-08-28")

    def test_baostock_login_failure_is_explicit(self):
        login = type("LoginResult", (), {"error_code": "1001", "error_msg": "登录失败"})()
        service = SecuritySyncDataService()
        with patch("app.security_sync_service.bs.login", return_value=login):
            with self.assertRaisesRegex(Exception, "BaoStock登录失败"):
                service._load_baostock_industry_items("")

    def test_industry_loader_falls_back_to_eastmoney(self):
        service = SecuritySyncDataService()
        items = [
            {
                "symbol": f"{index:06d}.SZ",
                "code": f"{index:06d}",
                "name": str(index),
                "industryCode": f"BK{index % 30:04d}",
                "industryName": f"行业{index % 30}",
                "classification": "东方财富行业板块",
                "sourceUpdateDate": "2026-08-30",
            }
            for index in range(1200)
        ]
        with patch.object(service, "_load_baostock_industry_items", side_effect=ConnectionError("blocked")):
            with patch.object(service, "_load_eastmoney_industry_items", return_value=(items, [])):
                result = service._load_industries("")

        self.assertEqual("Eastmoney", result["provider"])
        self.assertEqual(1200, result["itemCount"])
        self.assertEqual(30, result["industryCount"])
        self.assertTrue(any("降级" in item for item in result["warnings"]))

    def test_industry_loader_falls_back_to_sina(self):
        service = SecuritySyncDataService()
        items = [
            {
                "symbol": f"{index:06d}.SZ",
                "code": f"{index:06d}",
                "name": str(index),
                "industryCode": f"new_{index % 30:02d}",
                "industryName": f"行业{index % 30}",
                "classification": "新浪行业分类",
                "sourceUpdateDate": "2026-08-31",
            }
            for index in range(1200)
        ]
        with patch.object(service, "_load_baostock_industry_items", side_effect=ConnectionError("blocked")):
            with patch.object(service, "_load_eastmoney_industry_items", side_effect=ConnectionError("blocked")):
                with patch.object(service, "_load_sina_industry_items", return_value=(items, [])):
                    result = service._load_industries("")

        self.assertEqual("Sina", result["provider"])
        self.assertEqual(1200, result["itemCount"])
        self.assertEqual(30, result["industryCount"])
        self.assertTrue(any("新浪" in item for item in result["warnings"]))

    def test_sina_industries_normalizes_members_and_removes_conflicts(self):
        boards = pd.DataFrame(
            [["new_bank", "银行"], ["new_finance", "证券"]],
            columns=["label", "板块"],
        )
        bank = pd.DataFrame(
            [["600000", "浦发银行"], ["000001", "平安银行"]],
            columns=["code", "name"],
        )
        finance = pd.DataFrame(
            [["000001", "平安银行"], ["430047", "诺思兰德"]],
            columns=["code", "name"],
        )
        filler = pd.DataFrame(
            [[f"{index:06d}", str(index)] for index in range(1000, 2000)],
            columns=["code", "name"],
        )
        bank = pd.concat([bank, filler], ignore_index=True)
        service = SecuritySyncDataService()
        with patch.object(service, "_with_retries", side_effect=[boards, bank, finance]):
            with patch.object(service, "_throttle"):
                items, warnings = service._load_sina_industry_items()

        symbols = {item["symbol"] for item in items}
        self.assertIn("600000.SH", symbols)
        self.assertIn("430047.BJ", symbols)
        self.assertNotIn("000001.SZ", symbols)
        self.assertTrue(any("多行业冲突" in item for item in warnings))

    def test_incomplete_baostock_current_snapshot_falls_back_to_eastmoney(self):
        service = SecuritySyncDataService()
        universe = {
            "items": [
                {"symbol": f"{index:06d}.SZ", "type": "STOCK"}
                for index in range(100)
            ]
        }
        baostock_items = [
            {
                "symbol": f"{index:06d}.SZ",
                "industryName": f"行业{index % 25}",
                "classification": "证监会行业分类",
                "sourceUpdateDate": "2026-08-30",
            }
            for index in range(80)
        ]
        eastmoney_items = [
            {
                "symbol": f"{index:06d}.SZ",
                "industryName": f"行业{index % 25}",
                "classification": "东方财富行业板块",
                "sourceUpdateDate": "2026-08-31",
            }
            for index in range(100)
        ]
        with patch.object(service, "_load_baostock_industry_items", return_value=baostock_items):
            with patch.object(service, "universe", return_value=universe):
                with patch.object(service, "_load_eastmoney_industry_items", return_value=(eastmoney_items, [])):
                    result = service._load_industries("")

        self.assertEqual("Eastmoney", result["provider"])
        self.assertEqual(100, result["itemCount"])
        self.assertTrue(any("BaoStock不可用" in item for item in result["warnings"]))

    def test_historical_baostock_snapshot_does_not_use_current_universe_gate(self):
        service = SecuritySyncDataService()
        items = [
            {
                "symbol": f"{index:06d}.SZ",
                "industryName": f"行业{index % 25}",
                "classification": "证监会行业分类",
                "sourceUpdateDate": "2024-06-30",
            }
            for index in range(80)
        ]
        with patch.object(service, "_load_baostock_industry_items", return_value=items):
            with patch.object(service, "universe") as universe:
                result = service._load_industries("2024-06-30")

        self.assertEqual("BaoStock", result["provider"])
        universe.assert_not_called()

    def test_historical_industry_must_not_fall_back_to_current_eastmoney(self):
        service = SecuritySyncDataService()
        with patch.object(service, "_load_baostock_industry_items", side_effect=ConnectionError("blocked")):
            with patch.object(service, "_load_eastmoney_industry_items") as eastmoney:
                with self.assertRaisesRegex(Exception, "禁止降级"):
                    service._load_industries("2024-06-30")
        eastmoney.assert_not_called()

    def test_universe_prefers_exchange_stocks_and_keeps_delisted_history(self):
        stock_items = [
            {
                "symbol": f"{index:06d}.SZ",
                "code": f"{index:06d}",
                "name": str(index),
                "type": "STOCK",
                "exchange": "SZ",
                "region": "CN",
                "listingDate": "2020-01-01",
                "listedFlag": True,
            }
            for index in range(5000)
        ]
        etfs = pd.DataFrame(
            [["sh510050", "上证50ETF"], ["sz159915", "创业板ETF"]],
            columns=["代码", "名称"],
        )
        delisted = [{
            "symbol": "600001.SH",
            "code": "600001",
            "name": "退市样本",
            "type": "STOCK",
            "exchange": "SH",
            "region": "CN",
            "listingDate": "1998-01-01",
            "listedFlag": False,
        }]
        service = SecuritySyncDataService()
        with patch.object(service, "_load_exchange_stock_universe", return_value=stock_items):
            with patch.object(service, "_load_exchange_delisted_universe", return_value=delisted):
                with patch.object(service, "_with_retries", return_value=etfs):
                    with patch.object(service, "_throttle"):
                        result = service._load_universe()

        symbols = {item["symbol"] for item in result["items"]}
        self.assertIn("510050.SH", symbols)
        self.assertIn("159915.SZ", symbols)
        self.assertIn("600001.SH", symbols)
        self.assertFalse(next(item for item in result["items"] if item["symbol"] == "600001.SH")["listedFlag"])

    def test_exchange_stock_frame_normalizes_listing_industry_and_status(self):
        frame = pd.DataFrame(
            [["主板", "000001", "平安银行", "1991-04-03", 1, 1, "货币金融服务"]],
            columns=["板块", "A股代码", "A股简称", "A股上市日期", "A股总股本", "A股流通股本", "所属行业"],
        )
        items = SecuritySyncDataService._normalize_exchange_stock_frame(
            frame, "SZ", "SZ", True
        )

        self.assertEqual("000001.SZ", items[0]["symbol"])
        self.assertEqual("1991-04-03", items[0]["listingDate"])
        self.assertEqual("货币金融服务", items[0]["industryName"])
        self.assertTrue(items[0]["listedFlag"])

    def test_exchange_delisted_frame_keeps_official_effective_date(self):
        frame = pd.DataFrame(
            [["000003", "PT金田Ａ", "1991-01-14", "2002-06-14"]],
            columns=["证券代码", "证券简称", "上市日期", "终止上市日期"],
        )

        items = SecuritySyncDataService._normalize_exchange_stock_frame(
            frame, "SZ", "DELISTED", False
        )

        self.assertEqual("000003.SZ", items[0]["symbol"])
        self.assertEqual("2002-06-14", items[0]["delistingDate"])
        self.assertEqual("DELISTED", items[0]["delistingStatus"])
        self.assertFalse(items[0]["listedFlag"])

    def test_exchange_suspended_frame_distinguishes_suspension_date(self):
        frame = pd.DataFrame(
            [["600001", "邯郸钢铁", "1998-01-22", "2009-12-29"]],
            columns=["公司代码", "公司简称", "上市日期", "暂停上市日期"],
        )

        items = SecuritySyncDataService._normalize_exchange_stock_frame(
            frame, "SH", "DELISTED", False
        )

        self.assertEqual("2009-12-29", items[0]["delistingDate"])
        self.assertEqual("SUSPENDED", items[0]["delistingStatus"])

    def test_cninfo_industry_history_keeps_uniform_official_standards(self):
        frame = pd.DataFrame(
            [
                ["证监会行业分类标准(2012)", "J66", "金融业", "货币金融服务", None, None, "1991-04-03"],
                ["申银万国行业分类标准", "480301", "银行", "股份制银行", None, None, "2021-07-30"],
                ["中国上市公司协会上司公司行业分类标准", "J66", "金融业", "货币金融服务", None, None, "2024-02-08"],
            ],
            columns=["分类标准", "行业编码", "行业门类", "行业大类", "行业中类", "行业次类", "变更日期"],
        )
        items = SecuritySyncDataService._normalize_cninfo_industry_history(frame)

        self.assertEqual(2, len(items))
        self.assertEqual("货币金融服务", items[-1]["industryName"])
        self.assertEqual("2024-02-08", items[-1]["effectiveStartDate"])

    def test_cninfo_enrichment_combines_profile_and_industry_history(self):
        profile = pd.DataFrame(
            [["浦发银行", "1999-11-10", "货币金融服务"]],
            columns=["A股简称", "上市日期", "所属行业"],
        )
        history = pd.DataFrame(
            [["中国上市公司协会上市公司行业分类标准", "J66", "金融业", "货币金融服务", None, None, "2024-02-08"]],
            columns=["分类标准", "行业编码", "行业门类", "行业大类", "行业中类", "行业次类", "变更日期"],
        )
        service = SecuritySyncDataService()
        with patch.object(service, "_with_retries", side_effect=[profile, history]):
            with patch.object(service, "_throttle"):
                result = service._load_cninfo_enrichment("600000", "600000.SH")

        self.assertEqual("1999-11-10", result["listingDate"])
        self.assertEqual("货币金融服务", result["industryName"])
        self.assertEqual("J66", result["industryCode"])
        self.assertEqual(1, len(result["historyItems"]))

    @patch("app.security_sync_service.ak.stock_zh_a_daily")
    def test_stock_daily_maps_forward_adjustment_and_previous_close(
        self, sina_daily
    ):
        sina_daily.return_value = pd.DataFrame(
            [
                ["2026-07-28", 10, 11, 9, 10.5, 100, 1000],
                ["2026-07-29", 10.5, 12, 10, 11.5, 200, 2000],
                ["2026-07-30", 11.5, 13, 11, 12.5, 300, 3000],
            ],
            columns=["date", "open", "high", "low", "close", "volume", "amount"],
        )
        service = SecuritySyncDataService()
        with patch.object(service, "_should_seek_latest_bar", return_value=False):
            with patch.object(service, "_throttle"):
                result = service._load_daily("600519.SH", "STOCK", 2, "forward")

        self.assertEqual("AKShare新浪A股日K", result["source"])
        self.assertEqual(2, len(result["items"]))
        self.assertEqual(10.5, result["items"][0]["prevClose"])
        self.assertEqual(300, result["items"][1]["volume"])
        self.assertEqual("qfq", sina_daily.call_args.kwargs["adjust"])

    @patch("app.security_sync_service.ak.stock_zh_a_hist_tx")
    def test_etf_daily_uses_tencent_adjusted_history(self, tencent_daily):
        tencent_daily.return_value = pd.DataFrame(
            [["2026-07-30", 3.0, 3.1, 3.2, 2.9, 1000, 0.1, 3100]],
            columns=["date", "open", "close", "high", "low", "volume", "turnover", "amount"],
        )
        service = SecuritySyncDataService()
        with patch.object(service, "_should_seek_latest_bar", return_value=False):
            with patch.object(service, "_throttle"):
                result = service._load_daily("510050.SH", "ETF", 5, "forward")

        self.assertEqual("AKShare腾讯日K", result["source"])
        self.assertEqual(3.1, result["items"][0]["closePrice"])
        self.assertEqual("qfq", tencent_daily.call_args.kwargs["adjust"])

    @patch("app.security_sync_service.ak.stock_zh_a_hist_tx")
    @patch("app.security_sync_service.ak.stock_zh_a_daily")
    def test_stock_daily_selects_fresher_tencent_after_close(
        self, sina_daily, tencent_daily
    ):
        today = date.today()
        yesterday = today - timedelta(days=1)
        sina_daily.return_value = pd.DataFrame(
            [[str(yesterday), 10, 11, 9, 10.5, 100, 1000]],
            columns=["date", "open", "high", "low", "close", "volume", "amount"],
        )
        tencent_daily.return_value = pd.DataFrame(
            [[str(today), 10.5, 10.8, 11, 10.2, 200, 0.1, 2100]],
            columns=["date", "open", "close", "high", "low", "volume", "turnover", "amount"],
        )
        service = SecuritySyncDataService()
        with patch.object(service, "_should_seek_latest_bar", return_value=True):
            with patch.object(service, "_throttle"):
                result = service._load_daily("600519.SH", "STOCK", 5, "forward", True)

        self.assertEqual("AKShare腾讯日K", result["source"])
        self.assertEqual(str(today), result["items"][-1]["tradeDate"])

    @patch("app.security_sync_service.MARKET_DATA_SERVICE.snapshot")
    def test_stock_daily_completes_closed_day_from_minutes(self, snapshot):
        today = date.today()
        yesterday = today - timedelta(days=1)
        snapshot.return_value = {
            "marketStatus": "CLOSED",
            "stale": False,
            "intradayDailyK": {
                "tradeDate": str(today),
                "openPrice": 10.4,
                "highPrice": 10.9,
                "lowPrice": 10.2,
                "closePrice": 10.8,
                "prevClose": 10.5,
                "volume": 123456,
                "amount": 1333333,
                "closed": True,
            },
        }
        result = {
            "source": "AKShare新浪A股日K",
            "items": [{
                "tradeDate": str(yesterday),
                "closePrice": 10.5,
            }],
            "warnings": [],
        }
        service = SecuritySyncDataService()
        with patch.object(service, "_should_seek_latest_bar", return_value=True):
            completed = service._append_closed_intraday_bar(
                result, "600519.SH", "STOCK", "forward", today, 5, True
            )

        self.assertEqual(str(today), completed["items"][-1]["tradeDate"])
        self.assertEqual(10.8, completed["items"][-1]["closePrice"])
        self.assertIn("收盘分钟聚合", completed["source"])

    @patch("app.security_sync_service.MARKET_DATA_SERVICE.snapshot")
    def test_stock_daily_rejects_discontinuous_adjusted_prices(self, snapshot):
        today = date.today()
        snapshot.return_value = {
            "marketStatus": "CLOSED",
            "stale": False,
            "intradayDailyK": {
                "tradeDate": str(today),
                "openPrice": 8.0,
                "highPrice": 8.3,
                "lowPrice": 7.9,
                "closePrice": 8.2,
                "prevClose": 8.0,
                "volume": 123456,
                "amount": 1000000,
                "closed": True,
            },
        }
        result = {
            "source": "AKShare新浪A股日K",
            "items": [{"tradeDate": str(today - timedelta(days=1)), "closePrice": 10.5}],
            "warnings": [],
        }
        service = SecuritySyncDataService()
        with patch.object(service, "_should_seek_latest_bar", return_value=True):
            completed = service._append_closed_intraday_bar(
                result, "600519.SH", "STOCK", "forward", today, 5, True
            )

        self.assertEqual(1, len(completed["items"]))
        self.assertTrue(any("疑似除权日" in item for item in completed["warnings"]))

    @patch("app.security_sync_service.ak.stock_zh_a_hist_tx")
    @patch("app.security_sync_service.ak.stock_zh_a_daily")
    def test_stock_daily_falls_back_to_tencent(
        self, sina_daily, tencent_daily
    ):
        sina_daily.side_effect = ConnectionError("sina unavailable")
        tencent_daily.return_value = pd.DataFrame(
            [["2026-07-30", 10, 10.5, 11, 9.5, 100, 0.1, 1050]],
            columns=["date", "open", "close", "high", "low", "volume", "turnover", "amount"],
        )
        service = SecuritySyncDataService()
        with patch.object(service, "_should_seek_latest_bar", return_value=False):
            with patch.object(service, "_throttle"):
                result = service._load_daily("600519.SH", "STOCK", 5, "forward")

        self.assertEqual("AKShare腾讯日K", result["source"])

    @patch("app.security_sync_service.ak.stock_zh_a_hist")
    @patch("app.security_sync_service.ak.stock_zh_a_hist_tx")
    @patch("app.security_sync_service.ak.stock_zh_a_daily")
    def test_bse_daily_uses_sina_and_skips_unsupported_tencent_source(
        self, sina_daily, tencent_daily, eastmoney_daily
    ):
        sina_daily.return_value = pd.DataFrame(
            [["2026-10-29", 10, 12, 9, 11, 100, 1000]],
            columns=["date", "open", "high", "low", "close", "volume", "amount"],
        )
        service = SecuritySyncDataService()
        with patch.object(service, "_should_seek_latest_bar", return_value=False), \
                patch.object(service, "_throttle"), \
                patch.object(service, "_with_retries", side_effect=lambda loader: loader()):
            result = service._load_daily("920001.BJ", "STOCK", 5, "none")

        self.assertEqual("AKShare新浪A股日K", result["source"])
        tencent_daily.assert_not_called()
        eastmoney_daily.assert_not_called()

    @patch("app.security_sync_service.ak.stock_zh_a_hist")
    @patch("app.security_sync_service.ak.stock_zh_a_hist_tx")
    @patch("app.security_sync_service.ak.stock_zh_a_daily")
    def test_daily_provider_failure_isolated_and_detailed(
        self, sina_daily, tencent_daily, eastmoney_daily
    ):
        sina_daily.side_effect = KeyError("date")
        tencent_daily.side_effect = KeyError("qfq_factor")
        eastmoney_daily.side_effect = ConnectionError("remote closed")
        service = SecuritySyncDataService()
        with patch.object(service, "_should_seek_latest_bar", return_value=False), \
                patch.object(service, "_throttle"), \
                patch.object(service, "_with_retries", side_effect=lambda loader: loader()):
            with self.assertRaises(SecuritySyncDataError) as raised:
                service._load_daily("600519.SH", "STOCK", 5, "none")

        message = str(raised.exception)
        self.assertIn("AKShare新浪A股日K:KeyError", message)
        self.assertIn("AKShare腾讯日K:KeyError", message)
        self.assertIn("AKShare东方财富A股日K:ConnectionError(remote closed)", message)


    @patch("app.security_sync_service.INDEX_DATA_SERVICE.trend")
    def test_index_daily_uses_index_service_and_preserves_previous_close(
        self, trend
    ):
        trend.return_value = {
            "source": "TEST_INDEX",
            "prevClose": 3990,
            "dataTime": "2026-07-30 15:01:00",
            "warnings": [],
            "points": [
                {
                    "time": "2026-07-29",
                    "openPrice": 4000,
                    "highPrice": 4050,
                    "lowPrice": 3980,
                    "closePrice": 4020,
                    "volume": 1000,
                    "amount": 100000,
                },
                {
                    "time": "2026-07-30",
                    "openPrice": 4020,
                    "highPrice": 4080,
                    "lowPrice": 4010,
                    "closePrice": 4070,
                    "volume": 1200,
                    "amount": 130000,
                },
            ],
        }

        service = SecuritySyncDataService()
        with patch.object(service, "_should_seek_latest_bar", return_value=False):
            result = service._load_daily(
                "000300.SH", "INDEX", 5, "forward", True
            )

        self.assertEqual("INDEX", result["securityType"])
        self.assertEqual("TEST_INDEX", result["source"])
        self.assertEqual(3990, result["items"][0]["prevClose"])
        self.assertEqual(4020, result["items"][1]["prevClose"])
        self.assertIn("不复权", result["warnings"][0])
        trend.assert_called_once_with(
            code="000300.SH", period="day", limit=5, force_refresh=True
        )

    def test_convertible_bond_core_master_data_does_not_depend_on_redemption_feed(self):
        frame = pd.DataFrame([
            {
                "债券代码": "113001",
                "债券简称": "测试转债",
                "正股代码": "600001",
                "转股价": 12.34,
                "到期日": "2030-01-01",
            }
        ])

        items = SecuritySyncDataService()._normalize_convertible_bonds(frame, {})

        self.assertEqual(1, len(items))
        self.assertEqual("AVAILABLE", items[0]["masterDataStatus"])
        self.assertFalse(items[0]["redemptionStatusUpdated"])
if __name__ == "__main__":
    unittest.main()
