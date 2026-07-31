import unittest
from unittest.mock import patch

import pandas as pd

from app.news_service import NewsDataService, deduplicate, normalize_symbols


class NewsDataServiceTest(unittest.TestCase):
    def test_normalize_symbols_removes_market_suffix_and_duplicates(self):
        self.assertEqual(
            ["600519", "000001"],
            normalize_symbols("600519.SH,000001.SZ,600519"),
        )

    def test_deduplicate_merges_same_headline_from_different_sources(self):
        items = [
            {"title": "同一条市场快讯", "sourceUrl": "https://example.com/a"},
            {"title": "同一条市场快讯", "sourceUrl": "https://example.com/b"},
        ]

        self.assertEqual(1, len(deduplicate(items)))
    @patch("app.news_service.ak.stock_info_global_sina")
    def test_can_select_sina_as_single_news_source(self, sina):
        sina.return_value = pd.DataFrame(
            [["2026-07-30 10:00:00", "半导体板块盘中走强"]],
            columns=["时间", "内容"],
        )

        result = NewsDataService().search(
            keyword="科技芯片",
            keywords="芯片,半导体",
            trade_date="2026-07-30",
            limit=20,
            symbols="",
            source="sina",
        )

        self.assertEqual("sina", result["sourceKey"])
        self.assertEqual("新浪财经", result["items"][0]["mediaName"])
    @patch("app.news_service.ak.stock_info_global_ths")
    @patch("app.news_service.ak.stock_info_global_futu")
    @patch("app.news_service.ak.stock_info_global_sina")
    @patch("app.news_service.ak.stock_info_global_cls")
    @patch("app.news_service.ak.stock_info_global_em")
    @patch("app.news_service.ak.stock_news_em")
    def test_search_combines_related_stock_and_topic_news(
        self, stock_news, global_em, global_cls, global_sina, global_futu, global_ths
    ):
        global_sina.return_value = pd.DataFrame()
        global_futu.return_value = pd.DataFrame()
        global_ths.return_value = pd.DataFrame()
        stock_news.return_value = pd.DataFrame(
            [
                [
                    "688981",
                    "芯片公司发布新产品",
                    "公司披露最新研发进展",
                    "2026-07-30 09:10:00",
                    "证券时报网",
                    "http://example.com/stock-news",
                ],
                [
                    "688981",
                    "旧新闻",
                    "不是目标日期",
                    "2026-07-29 09:10:00",
                    "证券时报网",
                    "http://example.com/old-news",
                ],
            ],
            columns=["关键词", "新闻标题", "新闻内容", "发布时间", "文章来源", "新闻链接"],
        )
        global_em.return_value = pd.DataFrame(
            [
                ["半导体行业走强", "多家芯片企业上涨", "2026-07-30 09:20:00", "https://example.com/em"],
                ["猪肉价格变化", "养殖行业新闻", "2026-07-30 09:30:00", "https://example.com/other"],
            ],
            columns=["标题", "摘要", "发布时间", "链接"],
        )
        global_cls.return_value = pd.DataFrame(
            [["", "财联社7月30日电，人工智能芯片获得新进展。", "2026-07-30", "09:40:00"]],
            columns=["标题", "内容", "发布日期", "发布时间"],
        )

        result = NewsDataService().search(
            keyword="科技芯片",
            keywords="科技,芯片,半导体,人工智能",
            trade_date="2026-07-30",
            limit=20,
            symbols="688981.SH",
        )

        self.assertEqual("AKShare", result["provider"])
        self.assertEqual(3, len(result["items"]))
        self.assertEqual("财联社", result["items"][0]["mediaName"])
        self.assertEqual("https://example.com/stock-news", result["items"][2]["sourceUrl"])

    @patch("app.news_service.ak.stock_info_global_ths")
    @patch("app.news_service.ak.stock_info_global_futu")
    @patch("app.news_service.ak.stock_info_global_sina")
    @patch("app.news_service.ak.stock_info_global_cls")
    @patch("app.news_service.ak.stock_info_global_em")
    def test_whole_market_returns_latest_news_without_topic_filter(
        self, global_em, global_cls, global_sina, global_futu, global_ths
    ):
        global_sina.return_value = pd.DataFrame()
        global_futu.return_value = pd.DataFrame()
        global_ths.return_value = pd.DataFrame()
        global_em.return_value = pd.DataFrame(
            [["市场快讯", "A股开盘", "2026-07-30 09:30:00", "https://example.com/market"]],
            columns=["标题", "摘要", "发布时间", "链接"],
        )
        global_cls.return_value = pd.DataFrame()

        result = NewsDataService().search(
            keyword="全市场",
            keywords="A股",
            trade_date="2026-07-30",
            limit=20,
            symbols="",
        )

        self.assertEqual(1, len(result["items"]))
        self.assertEqual("市场快讯", result["items"][0]["title"])


    def test_empty_aggregate_result_is_not_cached(self):
        service = NewsDataService()
        loaders = [
            "_eastmoney_events",
            "_cls_events",
            "_sina_events",
            "_futu_events",
            "_ths_events",
        ]
        patches = [patch.object(service, name, return_value=[]) for name in loaders]
        mocks = [item.start() for item in patches]
        try:
            for _ in range(2):
                result = service.search(
                    keyword="A股",
                    keywords="A股",
                    trade_date="2026-07-30",
                    limit=20,
                    symbols="",
                )
                self.assertEqual([], result["items"])
            self.assertTrue(all(item.call_count == 2 for item in mocks))
        finally:
            for item in patches:
                item.stop()
if __name__ == "__main__":
    unittest.main()
