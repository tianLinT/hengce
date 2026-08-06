import unittest
from datetime import date, timedelta
from unittest.mock import patch

import pandas as pd

from app.security_sync_service import SecuritySyncDataService


class SecuritySyncDataServiceTest(unittest.TestCase):
    def test_universe_normalizes_stock_and_etf_symbols(self):
        stocks = pd.DataFrame(
            [["600519", "贵州茅台"], ["430047", "诺思兰德"]],
            columns=["code", "name"],
        )
        etfs = pd.DataFrame(
            [["sh510050", "上证50ETF"], ["sz159915", "创业板ETF"]],
            columns=["代码", "名称"],
        )
        service = SecuritySyncDataService()
        with patch.object(service, "_with_retries", side_effect=[stocks, etfs]):
            with patch.object(service, "_throttle"):
                result = service._load_universe()

        symbols = {item["symbol"] for item in result["items"]}
        self.assertEqual(
            {"600519.SH", "430047.BJ", "510050.SH", "159915.SZ"},
            symbols,
        )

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


if __name__ == "__main__":
    unittest.main()
