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

    @patch("app.insight_service.ak.stock_financial_abstract")
    def test_financial_keeps_latest_eight_periods(self, financial):
        columns = ["选项", "指标"] + [
            "20260331", "20251231", "20250930", "20250630", "20250331",
            "20241231", "20240930", "20240630", "20240331",
        ]
        financial.return_value = pd.DataFrame(
            [["常用指标", "归母净利润"] + list(range(9))],
            columns=columns,
        )

        result = InsightDataService().company(
            symbol="000001.SZ",
            view="financial",
            limit=100,
            force_refresh=False,
        )

        section = result["sections"][0]
        self.assertEqual(10, len(section["columns"]))
        self.assertNotIn("20240331", section["columns"])
        self.assertEqual("000001.SZ", result["symbol"])


if __name__ == "__main__":
    unittest.main()
