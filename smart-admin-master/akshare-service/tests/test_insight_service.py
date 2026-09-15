import unittest
from unittest.mock import patch

import pandas as pd

from app.insight_service import InsightDataService


class InsightDataServiceTest(unittest.TestCase):
    @patch("app.insight_service.ak.stock_market_activity_legu")
    @patch("app.insight_service.ak.stock_hot_search_baidu")
    @patch("app.insight_service.ak.stock_hot_up_em")
    @patch("app.insight_service.ak.stock_hot_rank_em")
    def test_heat_keeps_available_sections_when_some_sources_fail(
        self, hot_rank, hot_up, hot_search, activity
    ):
        hot_rank.side_effect = ConnectionError("unavailable")
        hot_up.side_effect = ConnectionError("unavailable")
        hot_search.side_effect = ConnectionError("unavailable")
        activity.return_value = pd.DataFrame(
            [["上涨", 3000], ["下跌", 2000]], columns=["item", "value"]
        )

        result = InsightDataService().market(
            view="heat",
            scope="",
            trade_date="2026-07-30",
            change_type="",
            limit=100,
            force_refresh=False,
        )

        self.assertEqual(1, len(result["sections"]))
        self.assertEqual("market-activity", result["sections"][0]["key"])
        self.assertEqual(3, len(result["warnings"]))

    @patch("app.insight_service.ak.stock_fund_flow_industry")
    def test_flow_limits_rows_and_preserves_columns(self, flow):
        flow.return_value = pd.DataFrame(
            [
                [1, "半导体", 3.2, 12.5],
                [2, "银行", -0.4, -2.1],
            ],
            columns=["序号", "行业", "行业-涨跌幅", "净额"],
        )

        result = InsightDataService().market(
            view="flow",
            scope="industry",
            trade_date="2026-07-30",
            change_type="",
            limit=1,
            force_refresh=False,
        )

        section = result["sections"][0]
        self.assertEqual(2, section["total"])
        self.assertEqual(1, len(section["rows"]))
        self.assertEqual(["序号", "行业", "行业-涨跌幅", "净额"], section["columns"])

    @patch("app.insight_service.ak.stock_changes_em")
    def test_stock_changes_hides_undocumented_related_info(self, changes):
        changes.return_value = pd.DataFrame(
            [["14:55:40", "301520", "万邦医药", "大笔买入", "36916.49,0,0.062894,1808884"]],
            columns=["时间", "代码", "名称", "板块", "相关信息"],
        )

        result = InsightDataService().market(
            view="changes",
            scope="stock",
            trade_date="2026-08-05",
            change_type="大笔买入",
            limit=100,
            force_refresh=False,
        )

        section = result["sections"][0]
        self.assertNotIn("相关信息", section["columns"])
        self.assertNotIn("相关信息", section["rows"][0])

    @patch("app.insight_service.ak.stock_financial_abstract")
    def test_financial_keeps_latest_twenty_periods(self, financial):
        columns = ["选项", "指标"] + [
            "20260331", "20251231", "20250930", "20250630", "20250331",
            "20241231", "20240930", "20240630", "20240331", "20231231",
            "20230930", "20230630", "20230331", "20221231", "20220930",
            "20220630", "20220331", "20211231", "20210930", "20210630",
            "20210331",
        ]
        financial.return_value = pd.DataFrame(
            [["常用指标", "归母净利润"] + list(range(21))],
            columns=columns,
        )

        result = InsightDataService().company(
            symbol="000001.SZ",
            view="financial",
            limit=100,
            force_refresh=False,
        )

        section = result["sections"][0]
        self.assertEqual(22, len(section["columns"]))
        self.assertNotIn("20210331", section["columns"])
        self.assertEqual("000001.SZ", result["symbol"])
        self.assertEqual("AVAILABLE", section["status"])

    @patch("app.insight_service.ak.stock_financial_abstract")
    def test_financial_returns_structured_timeout_reason(self, financial):
        financial.side_effect = TimeoutError("request timed out")

        result = InsightDataService().company(
            symbol="000001.SZ",
            view="financial",
            limit=100,
            force_refresh=True,
        )

        section = result["sections"][0]
        self.assertEqual("ERROR", section["status"])
        self.assertEqual("TIMEOUT", section["errorCategory"])
        self.assertEqual([], section["rows"])
        self.assertIn("请求超时", result["warnings"][0])


    @patch("app.insight_service.ak.stock_fund_flow_industry")
    def test_empty_market_result_is_not_cached(self, flow):
        flow.return_value = pd.DataFrame()
        service = InsightDataService()

        for _ in range(2):
            result = service.market(
                view="flow",
                scope="industry",
                trade_date="2026-07-30",
                change_type="",
                limit=100,
                force_refresh=False,
            )
            self.assertEqual([], result["sections"][0]["rows"])

        self.assertEqual(2, flow.call_count)

    @patch("app.insight_service.ak.stock_fund_flow_industry")
    def test_empty_refresh_returns_recent_successful_result(self, flow):
        flow.return_value = pd.DataFrame(
            [[1, "半导体", 3.2]], columns=["序号", "行业", "涨跌幅"]
        )
        service = InsightDataService()
        first = service.market(
            view="flow",
            scope="industry",
            trade_date="2026-07-30",
            change_type="",
            limit=100,
            force_refresh=False,
        )
        flow.return_value = pd.DataFrame()

        result = service.market(
            view="flow",
            scope="industry",
            trade_date="2026-07-30",
            change_type="",
            limit=100,
            force_refresh=True,
        )

        self.assertEqual(first["sections"], result["sections"])
        self.assertEqual("STALE", result["cacheStatus"])
        self.assertIn("上一次成功结果", result["warnings"][-1])


if __name__ == "__main__":
    unittest.main()
