import unittest
from datetime import date, timedelta
from unittest.mock import patch

import pandas as pd

from app.security_sync_service import SecuritySyncDataService


class SecuritySyncDataServiceTest(unittest.TestCase):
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
