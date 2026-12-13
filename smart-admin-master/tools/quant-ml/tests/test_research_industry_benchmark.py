import copy
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_industry_benchmark as benchmark
import research_portfolio as portfolio
import test_research_portfolio as portfolio_fixture
import test_research_protocol as protocol_fixture


def benchmark_config():
    return {"method": "FROZEN_INDUSTRY_BASKET_BUY_AND_HOLD", "definition": benchmark.DEFINITION,
            "cash_return_policy": "ZERO", "index_basis": "CNY_TOTAL_RETURN_INDEX",
            "series_identity": "SYNTHETIC_INDUSTRY_TR_V1", "weights_known_date": "2024-02-01",
            "weights": [{"industry_id": "TEST_INDUSTRY", "weight_pct": 40}]}


def attach_source(payload, evidence):
    config = evidence["execution"]["portfolio_benchmark"]
    dates = sorted({row["date"] for row in payload["market"]["rows"]})
    rows = [{"industry_id": "TEST_INDUSTRY", "date": value, "level": 100 + index / 2} for index, value in enumerate(dates)]
    payload["industry_benchmark"] = {"schema_version": "hengce.quant.industry-benchmark-source.v1", "source_reference": "SYNTHETIC_INDEX_ONLY",
                                     "index_basis": config["index_basis"], "series_identity": config["series_identity"],
                                     "weights_known_date": config["weights_known_date"], "weights": copy.deepcopy(config["weights"]),
                                     "weights_sha256": portfolio.digest(config["weights"]), "data_cutoff": dates[-1],
                                     "rows": rows, "rows_sha256": portfolio.digest(rows)}


class ResearchIndustryBenchmarkTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        self.fixture.spec["benchmark_definition"] = benchmark.DEFINITION
        self.fixture.documents["execution"]["portfolio_ledger"] = portfolio_fixture.config()
        self.fixture.documents["execution"]["portfolio_benchmark"] = benchmark_config()
        self.fixture.save_document("execution")
        self.spec, self.evidence = self.fixture.spec, self.fixture.documents
        self.payload = portfolio_fixture.fixture_payload(self.spec, self.evidence)
        attach_source(self.payload, self.evidence)

    def generate(self):
        source = self.payload.get("industry_benchmark")
        if source:
            source["rows_sha256"] = portfolio.digest(source["rows"])
            source["weights_sha256"] = portfolio.digest(source["weights"])
        portfolio_fixture.reseal(self.payload)
        return portfolio.generate(self.spec, self.evidence, self.payload)

    def test_common_gross_industry_basket_includes_frozen_cash_and_can_beat_positive_portfolio(self):
        report = self.generate()
        basket = report["industry_benchmark"]
        self.assertEqual(60, basket["cash_weight_pct"])
        self.assertEqual(10400, basket["daily"][-1]["gross_benchmark_nav_cny"])
        self.assertEqual(4, basket["total_return_pct"])
        arm = report["arms"]["A_BASELINE"]
        self.assertGreater(arm["risk"]["total_return_pct"], 0)
        self.assertAlmostEqual(-3.1215, arm["industry_comparison"]["net_minus_gross_basket_pp"])
        self.assertFalse(report["eligible_for_adoption"])

    def test_missing_level_does_not_become_zero_or_forward_fill(self):
        self.payload["industry_benchmark"]["rows"].pop(3)
        report = self.generate()
        self.assertEqual("BENCHMARK_LEVELS_INCOMPLETE", report["industry_benchmark"]["status"])
        self.assertEqual(1, len(report["industry_benchmark"]["missing"]))
        self.assertAlmostEqual(.8785, report["arms"]["A_BASELINE"]["risk"]["total_return_pct"])
        self.assertIsNone(report["arms"]["A_BASELINE"]["industry_comparison"]["net_minus_gross_basket_pp"])
        self.assertIsNone(report["comparisons"]["B_CALIBRATION_EV"]["fixed_industry_basket_excess_delta_pp"])

    def test_missing_source_retains_explicit_unavailable_benchmark(self):
        del self.payload["industry_benchmark"]
        self.assertEqual("BENCHMARK_SOURCE_MISSING", self.generate()["industry_benchmark"]["status"])

    def test_future_weight_identity_price_index_and_excess_leverage_are_rejected(self):
        original = copy.deepcopy(self.payload)
        for key, value in (("weights_known_date", "2024-03-10"), ("series_identity", "OTHER_SERIES"), ("index_basis", "PRICE_INDEX")):
            self.payload = copy.deepcopy(original)
            self.payload["industry_benchmark"][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.generate()
        self.payload = copy.deepcopy(original)
        self.evidence["execution"]["portfolio_benchmark"]["weights"][0]["weight_pct"] = 80
        with self.assertRaisesRegex(ValueError, "隐含杠杆"):
            self.generate()

    def test_weights_must_be_known_before_first_observation(self):
        self.evidence["execution"]["portfolio_benchmark"]["weights_known_date"] = self.payload["market"]["rows"][0]["date"]
        with self.assertRaisesRegex(ValueError, "首观察日前"):
            self.generate()

    def test_same_benchmark_does_not_hide_cash_or_change_pair_delta(self):
        source = self.payload["arms"]["B_CALIBRATION_EV"]
        source["orders"] = []
        source["opportunities"][0].update(status="UNFILLED", reason="SYNTHETIC_NO_FILL")
        report = self.generate()
        self.assertEqual(-4, report["arms"]["B_CALIBRATION_EV"]["industry_comparison"]["net_minus_gross_basket_pp"])
        self.assertAlmostEqual(-.8785, report["comparisons"]["B_CALIBRATION_EV"]["fixed_industry_basket_excess_delta_pp"])
