import time
import unittest
from unittest.mock import Mock, patch

import pandas as pd

from app.index_service import IndexDataService


class IndexDataServiceTest(unittest.TestCase):
    @patch("app.index_service.requests.get")
    def test_tencent_quotes_are_normalized(self, request_get):
        fields = [""] * 50
        fields[1] = "上证指数"
        fields[3] = "3804.69"
        fields[4] = "3828.47"
        fields[5] = "3812.11"
        fields[30] = "20260730150000"
        fields[31] = "-23.78"
        fields[32] = "-0.62"
        fields[33] = "3839.34"
        fields[34] = "3767.50"
        fields[35] = "3804.69/592298923/1106477266462"
        fields[36] = "592298923"
        response = Mock()
        response.content = ('v_sh000001="' + "~".join(fields) + '";').encode("gbk")
        request_get.return_value = response

        result = IndexDataService()._fetch_tencent_quotes()

        self.assertEqual(1, len(result))
        self.assertEqual("000001.SH", result[0]["code"])
        self.assertEqual(1106477266462, result[0]["amount"])
        self.assertAlmostEqual(1.88, result[0]["amplitude"], places=2)

    @patch("app.index_service.ak.stock_zh_a_minute")
    def test_intraday_uses_latest_trade_date_and_filters_lunch(self, minute_fetch):
        minute_fetch.return_value = pd.DataFrame(
            [
                ["2026-07-29 15:00:00", 10, 11, 9, 10.5, 100, 1000],
                ["2026-07-30 09:30:00", 11, 12, 10, 11.5, 200, 2000],
                ["2026-07-30 12:00:00", 99, 99, 99, 99, 1, 1],
                ["2026-07-30 13:00:00", 11.5, 12.5, 11, 12, 300, 3000],
            ],
            columns=["day", "open", "high", "low", "close", "volume", "amount"],
        )
        service = IndexDataService()
        definition = service._find_definition("000001.SH")
        with patch.object(service, "_previous_close", return_value=10.5):
            result = service._load_minute_trend(definition, "intraday")

        self.assertEqual(2, len(result["points"]))
        self.assertEqual("2026-07-30 09:30:00", result["points"][0]["time"])
        self.assertEqual(10.5, result["prevClose"])

    def test_weekly_history_uses_real_last_trade_date(self):
        frame = pd.DataFrame(
            [
                ["2026-07-27", 10, 11, 9, 10.5, 100, 1000],
                ["2026-07-28", 10.5, 12, 10, 11.5, 200, 2000],
                ["2026-08-03", 12, 13, 11, 12.5, 300, 3000],
            ],
            columns=["时间", "开盘", "最高", "最低", "收盘", "成交量", "成交额"],
        )
        frame["时间"] = pd.to_datetime(frame["时间"])
        service = IndexDataService()
        definition = service._find_definition("000001.SH")
        with patch.object(
            service, "_daily_frame", return_value=(frame, "TEST")
        ):
            result = service._load_history_trend(definition, "week", 10)

        self.assertEqual(2, len(result["points"]))
        self.assertEqual("2026-07-28", result["points"][0]["time"])
        self.assertEqual(12, result["points"][0]["highPrice"])

    def test_expired_cache_is_returned_when_refresh_fails(self):
        service = IndexDataService()
        first = service._load_cached(
            "test", 1, False, lambda: {"warnings": [], "value": 1}, "failed"
        )
        self.assertEqual(1, first["value"])
        service._cache["test"].expires_at = time.monotonic() - 1

        result = service._load_cached(
            "test", 1, False, lambda: (_ for _ in ()).throw(ConnectionError()), "failed"
        )

        self.assertTrue(result["stale"])
        self.assertIn("上一次成功缓存", result["warnings"][0])


    def test_snapshot_uses_shared_contract_and_aggregates_period(self):
        service = IndexDataService()
        trend = {
            "source": "TEST",
            "prevClose": 9.8,
            "dataTime": "2026-07-30 09:35:01",
            "stale": False,
            "warnings": [],
            "points": [
                {
                    "time": "2026-07-30 09:30:00",
                    "openPrice": 10,
                    "highPrice": 10.2,
                    "lowPrice": 9.9,
                    "closePrice": 10.1,
                    "volume": 100,
                    "amount": 1000,
                },
                {
                    "time": "2026-07-30 09:31:00",
                    "openPrice": 10.1,
                    "highPrice": 10.4,
                    "lowPrice": 10,
                    "closePrice": 10.3,
                    "volume": 200,
                    "amount": 2100,
                },
                {
                    "time": "2026-07-30 13:01:00",
                    "openPrice": 10.3,
                    "highPrice": 10.7,
                    "lowPrice": 10.2,
                    "closePrice": 10.6,
                    "volume": 300,
                    "amount": 3200,
                },
            ],
        }
        with patch.object(service, "trend", return_value=trend):
            result = service.snapshot("000300.SH", "5")

        self.assertEqual("INDEX", result["securityType"])
        self.assertEqual("5", result["period"])
        self.assertEqual(2, len(result["minuteBars"]))
        self.assertEqual(10, result["minuteBars"][0]["openPrice"])
        self.assertEqual(10.4, result["minuteBars"][0]["highPrice"])
        self.assertEqual(300, result["minuteBars"][0]["volume"])
        self.assertEqual(10.6, result["quote"]["lastPrice"])

    def test_snapshot_rejects_unsupported_period(self):
        with self.assertRaisesRegex(Exception, "period仅支持"):
            IndexDataService().snapshot("000300.SH", "2")
if __name__ == "__main__":
    unittest.main()
