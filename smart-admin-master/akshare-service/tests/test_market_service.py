import unittest
from unittest.mock import Mock, patch
from datetime import date, datetime
from zoneinfo import ZoneInfo

import pandas as pd

from app.market_service import MarketDataService, normalize_symbol, resolve_market_status


class MarketDataServiceTest(unittest.TestCase):
    def test_normalize_symbol(self):
        self.assertEqual(("600519", "600519.SH"), normalize_symbol("600519.SH"))
        self.assertEqual(("000001", "000001.SZ"), normalize_symbol("000001"))

    def test_build_snapshot_normalizes_volume_to_shares(self):
        frame = pd.DataFrame(
            [
                ["2026-07-29 09:31:00", 10.0, 10.1, 10.2, 9.9, 100, 101000],
                ["2026-07-29 09:32:00", 10.1, 10.2, 10.3, 10.0, 200, 203000],
            ],
            columns=["时间", "开盘", "收盘", "最高", "最低", "成交量", "成交额"],
        )
        frame["时间"] = pd.to_datetime(frame["时间"])
        snapshot = MarketDataService()._build_snapshot(
            frame, "000001.SZ", "STOCK", "1", date(2026, 7, 29)
        )
        self.assertEqual(30000, snapshot["intradayDailyK"]["volume"])
        self.assertEqual(2, len(snapshot["minuteBars"]))

    def test_build_snapshot_filters_non_trading_and_lunch_break_rows(self):
        frame = pd.DataFrame(
            [
                ["2026-07-29 09:29:00", 10.0, 10.0, 10.0, 10.0, 1, 1000],
                ["2026-07-29 09:30:00", 10.0, 10.1, 10.2, 9.9, 2, 2000],
                ["2026-07-29 11:30:00", 10.1, 10.2, 10.3, 10.0, 3, 3000],
                ["2026-07-29 11:31:00", 99.0, 99.0, 99.0, 99.0, 4, 4000],
                ["2026-07-29 12:00:00", 99.0, 99.0, 99.0, 99.0, 5, 5000],
                ["2026-07-29 13:00:00", 10.2, 10.3, 10.4, 10.1, 6, 6000],
                ["2026-07-29 15:00:00", 10.3, 10.4, 10.5, 10.2, 7, 7000],
                ["2026-07-29 15:01:00", 99.0, 99.0, 99.0, 99.0, 8, 8000],
            ],
            columns=["时间", "开盘", "收盘", "最高", "最低", "成交量", "成交额"],
        )
        frame["时间"] = pd.to_datetime(frame["时间"])

        snapshot = MarketDataService()._build_snapshot(
            frame, "000001.SZ", "STOCK", "1", date(2026, 7, 29)
        )

        self.assertEqual(
            ["09:30:00", "11:30:00", "13:00:00", "15:00:00"],
            [item["time"][-8:] for item in snapshot["minuteBars"]],
        )
        self.assertEqual(10.5, snapshot["intradayDailyK"]["highPrice"])
        self.assertEqual(1800, snapshot["intradayDailyK"]["volume"])
    @patch("app.market_service.ak.stock_zh_a_minute")
    @patch("app.market_service.ak.stock_zh_a_hist_min_em")
    def test_fetch_minutes_falls_back_to_sina_and_normalizes_volume(
        self, eastmoney_fetch, sina_fetch
    ):
        eastmoney_fetch.side_effect = ConnectionError("upstream disconnected")
        sina_fetch.return_value = pd.DataFrame(
            [["2026-07-29 15:00:00", "87.000", "87.200", "86.930", "87.010", "353100", "30723231"]],
            columns=["day", "open", "high", "low", "close", "volume", "amount"],
        )

        frame = MarketDataService()._fetch_minutes(
            "000333", "STOCK", "5", date(2026, 7, 29)
        )
        snapshot = MarketDataService()._build_snapshot(
            frame, "000333.SZ", "STOCK", "5", date(2026, 7, 29)
        )

        self.assertEqual("SINA_PUBLIC", snapshot["source"])
        self.assertEqual(353100, snapshot["quote"]["volume"])
        self.assertIn("已自动切换新浪", snapshot["warnings"][0])
        sina_fetch.assert_called_once_with(
            symbol="sz000333", period="5", adjust=""
        )

    @patch("app.market_service.requests.get")
    def test_fetch_stock_quote_details_maps_ttm_and_market_values(self, request_get):
        response = Mock()
        response.json.return_value = {
            "data": {
                "f168": 1.25,
                "f164": 18.76,
                "f116": 100_000_000_000,
                "f117": 75_000_000_000,
            }
        }
        request_get.return_value = response

        result = MarketDataService()._fetch_stock_quote_details("600519")

        self.assertEqual(1.25, result["turnoverRate"])
        self.assertEqual(18.76, result["peTtm"])
        self.assertEqual(100_000_000_000, result["totalMarketValue"])
        self.assertEqual(75_000_000_000, result["floatMarketValue"])
        request_get.assert_called_once()
        self.assertEqual("1.600519", request_get.call_args.kwargs["params"]["secid"])

    @patch("app.market_service.requests.get")
    def test_stock_quote_details_fall_back_to_tencent(self, request_get):
        response = Mock()
        fields = [""] * 46
        fields[2] = "000333"
        fields[38] = "0.69"
        fields[39] = "15.01"
        fields[44] = "5988.27"
        fields[45] = "6635.58"
        response.content = ('v_sz000333="' + "~".join(fields) + '";').encode("gbk")
        request_get.side_effect = [ConnectionError("eastmoney unavailable"), response]

        result = MarketDataService()._fetch_stock_quote_details("000333")

        self.assertEqual(0.69, result["turnoverRate"])
        self.assertEqual(15.01, result["peTtm"])
        self.assertEqual(663_558_000_000, result["totalMarketValue"])
        self.assertEqual(598_827_000_000, result["floatMarketValue"])
        self.assertEqual(2, request_get.call_count)

    def test_quote_details_are_merged_into_snapshot(self):
        frame = pd.DataFrame(
            [["2026-07-29 09:30:00", 10.0, 10.1, 10.2, 9.9, 100, 101000]],
            columns=["时间", "开盘", "收盘", "最高", "最低", "成交量", "成交额"],
        )
        frame["时间"] = pd.to_datetime(frame["时间"])

        snapshot = MarketDataService()._build_snapshot(
            frame,
            "600519.SH",
            "STOCK",
            "1",
            date(2026, 7, 29),
            {"turnoverRate": 1.25, "peTtm": 18.76},
        )

        self.assertEqual(1.25, snapshot["quote"]["turnoverRate"])
        self.assertEqual(18.76, snapshot["quote"]["peTtm"])

    def test_market_status(self):
        zone = ZoneInfo("Asia/Shanghai")
        self.assertEqual(
            "TRADING",
            resolve_market_status(date(2026, 7, 29), datetime(2026, 7, 29, 10, 0, tzinfo=zone)),
        )
        self.assertEqual(
            "CLOSED",
            resolve_market_status(date(2026, 7, 29), datetime(2026, 7, 29, 16, 0, tzinfo=zone)),
        )


if __name__ == "__main__":
    unittest.main()
