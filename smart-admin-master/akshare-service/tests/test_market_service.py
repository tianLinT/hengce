import time
import unittest
from concurrent.futures import ThreadPoolExecutor
from threading import Event
from unittest.mock import Mock, patch
from datetime import date, datetime
from zoneinfo import ZoneInfo

import pandas as pd

from app.config import CONFIG
from app.market_service import (
    MarketDataService,
    normalize_symbol,
    quote_is_delayed,
    resolve_market_status,
)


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
    def test_live_fetch_prefers_sina(self, eastmoney_fetch, sina_fetch):
        sina_fetch.return_value = pd.DataFrame(
            [["2026-07-30 09:31:00", "10.0", "10.1", "9.9", "10.05", "10000", "100500"]],
            columns=["day", "open", "high", "low", "close", "volume", "amount"],
        )

        frame = MarketDataService()._fetch_minutes(
            "000001", "STOCK", "1", None
        )

        self.assertEqual("SINA_PUBLIC", frame.attrs["source"])
        self.assertEqual(100, frame.iloc[0]["成交量"])
        sina_fetch.assert_called_once_with(
            symbol="sz000001", period="1", adjust=""
        )
        eastmoney_fetch.assert_not_called()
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
                "f60": 99.5,
                "f168": 1.25,
                "f164": 18.76,
                "f116": 100_000_000_000,
                "f117": 75_000_000_000,
                "f51": 109.45,
                "f52": 89.55,
            }
        }
        request_get.return_value = response

        result = MarketDataService()._fetch_stock_quote_details("600519")

        self.assertEqual(99.5, result["prevClose"])
        self.assertEqual(1.25, result["turnoverRate"])
        self.assertEqual(18.76, result["peTtm"])
        self.assertEqual(100_000_000_000, result["totalMarketValue"])
        self.assertEqual(75_000_000_000, result["floatMarketValue"])
        self.assertEqual(109.45, result["upperLimitPrice"])
        self.assertEqual(89.55, result["lowerLimitPrice"])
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

    def test_quote_details_supply_previous_close_for_live_day(self):
        today = date.today()
        frame = pd.DataFrame(
            [[f"{today} 09:30:00", 10.0, 10.1, 10.2, 9.9, 100, 101000]],
            columns=["时间", "开盘", "收盘", "最高", "最低", "成交量", "成交额"],
        )
        frame["时间"] = pd.to_datetime(frame["时间"])

        snapshot = MarketDataService()._build_snapshot(
            frame,
            "000001.SZ",
            "STOCK",
            "1",
            None,
            {"prevClose": 9.8},
        )

        self.assertEqual(9.8, snapshot["quote"]["prevClose"])
        self.assertAlmostEqual(0.3, snapshot["quote"]["changeAmount"])
    def test_market_status(self):
        zone = ZoneInfo("Asia/Shanghai")
        cases = [
            ((9, 14), "PRE_OPEN"), ((9, 15), "AUCTION_CANCELABLE"),
            ((9, 20), "AUCTION_LOCKED"), ((9, 25), "PRE_OPEN_WAIT"),
            ((9, 30), "TRADING_AM"), ((11, 30), "TRADING_AM"),
            ((11, 31), "LUNCH_BREAK"), ((13, 0), "TRADING_PM"),
            ((15, 0), "TRADING_PM"), ((15, 1), "CLOSED"),
        ]
        for (hour, minute), expected in cases:
            with self.subTest(hour=hour, minute=minute):
                self.assertEqual(
                    expected,
                    resolve_market_status(date(2026, 7, 29), datetime(2026, 7, 29, hour, minute, tzinfo=zone)),
                )

    def test_minute_bar_uses_end_time_semantics(self):
        frame = pd.DataFrame(
            [["2026-07-29 09:35:00", 10.0, 10.1, 10.2, 9.9, 100, 101000]],
            columns=["时间", "开盘", "收盘", "最高", "最低", "成交量", "成交额"],
        )
        frame["时间"] = pd.to_datetime(frame["时间"])
        snapshot = MarketDataService()._build_snapshot(frame, "000001.SZ", "STOCK", "5", date(2026, 7, 29))
        bar = snapshot["minuteBars"][0]
        self.assertEqual("2026-07-29 09:35:00", bar["time"])
        self.assertEqual("2026-07-29 09:30:00", bar["barStart"])
        self.assertEqual(bar["time"], bar["barEnd"])
        self.assertEqual(bar["barEnd"], bar["availableTime"])

    def test_five_minute_quote_allows_period_age_and_network_grace(self):
        zone = ZoneInfo("Asia/Shanghai")
        now = datetime(2026, 7, 31, 14, 20, tzinfo=zone)
        self.assertFalse(
            quote_is_delayed(datetime(2026, 7, 31, 14, 16, tzinfo=zone), now, "5")
        )
        self.assertTrue(
            quote_is_delayed(datetime(2026, 7, 31, 14, 12, tzinfo=zone), now, "5")
        )

    def test_forming_bar_end_time_is_not_treated_as_stale_quote(self):
        zone = ZoneInfo("Asia/Shanghai")
        now = datetime(2026, 7, 31, 14, 18, tzinfo=zone)
        rows = pd.DataFrame(
            [["2026-07-31 14:20:00", 10.0, 10.1, 10.2, 9.9, 100, 101000]],
            columns=["时间", "开盘", "收盘", "最高", "最低", "成交量", "成交额"],
        )
        rows["时间"] = pd.to_datetime(rows["时间"])

        quote = MarketDataService()._build_quote(rows, 9.8, now, "5")

        self.assertEqual("2026-07-31 14:18:00", quote["quoteTime"])
        expected = int(datetime(2026, 7, 31, 14, 20, tzinfo=zone).timestamp() * 1000)
        self.assertEqual(expected, quote["sourceTimestamp"])
        self.assertFalse(quote["delayedFlag"])

    def test_implausibly_future_bar_is_rejected(self):
        zone = ZoneInfo("Asia/Shanghai")
        now = datetime(2026, 7, 31, 14, 18, tzinfo=zone)
        self.assertTrue(
            quote_is_delayed(datetime(2026, 7, 31, 14, 25, tzinfo=zone), now, "5")
        )

    @patch.object(MarketDataService, "_load_quote_details", return_value=({}, None))
    @patch.object(MarketDataService, "_fetch_minutes", side_effect=RuntimeError("upstream failed"))
    def test_refresh_failure_keeps_cached_snapshot_stale(self, _minute_fetch, _detail_fetch):
        service = MarketDataService()
        service._put_cache(
            ("000001.SZ", "STOCK", "5", None),
            {"stale": False, "warnings": [], "quote": {"lastPrice": 10.0}},
        )

        snapshot = service.snapshot("000001.SZ", "STOCK", "5", None, True)

        self.assertTrue(snapshot["stale"])
        self.assertIn("cached data is returned", snapshot["warnings"][-1])

    def test_concurrent_cache_misses_share_one_upstream_refresh(self):
        service = MarketDataService()
        upstream_started = Event()
        release_upstream = Event()

        def fetch_minutes(*_args):
            upstream_started.set()
            release_upstream.wait(timeout=2)
            return pd.DataFrame()

        with patch.object(service, "_fetch_minutes", side_effect=fetch_minutes) as minute_fetch, \
                patch.object(service, "_load_quote_details", return_value=({}, None)), \
                patch.object(service, "_build_snapshot", return_value={"minuteBars": []}):
            with ThreadPoolExecutor(max_workers=5) as executor:
                futures = [
                    executor.submit(
                        service.snapshot, "000001.SZ", "STOCK", "1", None, False
                    )
                    for _ in range(5)
                ]
                self.assertTrue(upstream_started.wait(timeout=1))
                release_upstream.set()
                results = [future.result(timeout=2) for future in futures]

        self.assertEqual(1, minute_fetch.call_count)
        self.assertTrue(all(result.get("minuteBars") == [] for result in results))
        self.assertEqual(1, sum(result.get("cacheStatus") == "MISS" for result in results))
        self.assertEqual(4, sum(result.get("cacheStatus") == "HIT" for result in results))

    def test_refresh_ahead_returns_current_cache_and_updates_in_background(self):
        service = MarketDataService()
        key = ("000001.SZ", "STOCK", "1", None)
        current = {"stale": False, "warnings": [], "minuteBars": ["old"]}
        updated = {"stale": False, "warnings": [], "minuteBars": ["new"]}
        service._put_cache(key, current)
        with service._lock:
            service._cache[key].expires_at = (
                time.monotonic() + max(0.1, CONFIG.market.refresh_ahead_seconds / 2)
            )
        refresh_done = Event()

        def build_snapshot(*_args):
            refresh_done.set()
            return updated

        with patch.object(service, "_fetch_minutes", return_value=pd.DataFrame()) as minute_fetch, \
                patch.object(service, "_load_quote_details", return_value=({}, None)), \
                patch.object(service, "_build_snapshot", side_effect=build_snapshot):
            result = service.snapshot("000001.SZ", "STOCK", "1", None, False)
            self.assertEqual(["old"], result.get("minuteBars"))
            self.assertEqual("HIT", result.get("cacheStatus"))
            self.assertNotIn("cacheStatus", current)
            self.assertTrue(refresh_done.wait(timeout=2))
            deadline = time.monotonic() + 2
            while service._get_cache(key, allow_expired=True) is not updated and time.monotonic() < deadline:
                time.sleep(0.01)

        self.assertEqual(1, minute_fetch.call_count)
        self.assertIs(updated, service._get_cache(key, allow_expired=True))

    def test_recently_expired_cache_returns_immediately_while_refreshing(self):
        service = MarketDataService()
        key = ("000001.SZ", "STOCK", "1", None)
        current = {"stale": False, "warnings": [], "minuteBars": ["old"]}
        service._put_cache(key, current)
        with service._lock:
            service._cache[key].expires_at = time.monotonic() - 1
        release_upstream = Event()

        def fetch_minutes(*_args):
            release_upstream.wait(timeout=2)
            return pd.DataFrame()

        with patch.object(service, "_fetch_minutes", side_effect=fetch_minutes), \
                patch.object(service, "_load_quote_details", return_value=({}, None)), \
                patch.object(service, "_build_snapshot", return_value={"minuteBars": ["new"]}):
            started = time.perf_counter()
            result = service.snapshot("000001.SZ", "STOCK", "1", None, False)
            elapsed = time.perf_counter() - started
            self.assertLess(elapsed, 0.5)
            self.assertTrue(result["stale"])
            self.assertIn("后台刷新", result["warnings"][-1])
            release_upstream.set()
            deadline = time.monotonic() + 2
            while key in service._background_refreshing and time.monotonic() < deadline:
                time.sleep(0.01)

        self.assertNotIn(key, service._background_refreshing)

    def test_empty_snapshot_does_not_reference_missing_source(self):
        zone = ZoneInfo("Asia/Shanghai")
        result = MarketDataService._empty_snapshot(
            "000001.SZ", "STOCK", "1", datetime(2026, 7, 29, 10, 0, tzinfo=zone), "NO_DATA"
        )
        self.assertEqual("NO_DATA", result["source"])


if __name__ == "__main__":
    unittest.main()
