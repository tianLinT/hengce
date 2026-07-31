import unittest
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
        with patch.object(service, "_throttle"):
            result = service._load_daily("510050.SH", "ETF", 5, "forward")

        self.assertEqual("AKShare腾讯日K", result["source"])
        self.assertEqual(3.1, result["items"][0]["closePrice"])
        self.assertEqual("qfq", tencent_daily.call_args.kwargs["adjust"])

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
        with patch.object(service, "_throttle"):
            result = service._load_daily("600519.SH", "STOCK", 5, "forward")

        self.assertEqual("AKShare腾讯日K", result["source"])


if __name__ == "__main__":
    unittest.main()
