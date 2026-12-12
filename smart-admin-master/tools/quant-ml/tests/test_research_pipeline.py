import copy
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_pipeline as pipeline
import test_research_protocol as protocol_fixture
import test_research_labels as label_fixture
import research_labels
import research_comparison


class ResearchPipelineTest(unittest.TestCase):
    def setUp(self):
        fixture = protocol_fixture.ResearchProtocolTest("test_repeated_registration_does_not_change_original_record")
        fixture.setUp()
        self.addCleanup(fixture.doCleanups)
        calibration = {"event": "DIRECTION_POSITIVE", "horizon": 20,
                       "prior": {"source": "DEVELOPMENT_ONLY", "label_end": "2023-02-01", "alpha": 1, "beta": 1},
                       "bin_edges": [0, 100], "min_events": 20, "min_securities": 10, "min_months": 5, "seed": 19}
        payoffs = {"development_label_end": "2023-02-01", "horizon": 20,
                   "outcome_definition": "TEST_ONLY", "return_basis": "GROSS_PCT_FROM_EXECUTABLE_ENTRY",
                   "min_events": 20, "min_securities": 10}
        methods = {"calibration": calibration, "payoffs": payoffs}
        arms = fixture.documents["variants"]["arms"]
        arms["B_CALIBRATION_EV"]["parameters"]["calibration_ev"] = methods
        arms["D_COMBINED"]["parameters"]["calibration_ev"] = copy.deepcopy(methods)
        fixture.save_document("variants")
        self.fixture = fixture
        self.bundle = fixture.register()
        self.output = fixture.root / "runs"

    def rows(self, partition):
        result = []
        for row in self.fixture.documents["observations"]["rows"]:
            if row["partition"] == partition:
                result.append({"security_id": row["security_id"], "observation_date": row["observation_date"],
                               "label_date": row["label_dates"]["20"], "event": "DIRECTION_POSITIVE",
                               "horizon": 20, "outcome": 1, "signal": 50})
        return result

    def test_frozen_model_and_evaluation_records_bind_same_protocol_and_replay_idempotently(self):
        rows = self.rows("calibration")
        model = pipeline.run(self.bundle, "fit-calibration", rows, self.output)
        before = model.read_bytes()
        self.assertEqual(model, pipeline.run(self.bundle, "fit-calibration", rows, self.output))
        self.assertEqual(before, model.read_bytes())
        report = pipeline.run(self.bundle, "evaluate-calibration", self.rows("final_holdout"), self.output, model)
        sealed = pipeline.verify_record(report)
        self.assertEqual(self.bundle.name, sealed["request"]["protocol_sha256"])
        self.assertFalse(sealed["result"]["formal_allowed"])
        self.assertEqual("INSUFFICIENT_SUPPORT", sealed["result"]["status"])

    def test_changed_sample_label_partition_or_omissions_are_rejected(self):
        for change in ("security_id", "label_date", "partition", "empty"):
            rows = self.rows("calibration")
            if change == "security_id":
                rows[0][change] = 99
            elif change == "label_date":
                rows[0][change] = "2023-04-01"
            elif change == "partition":
                rows[0][change] = "final_holdout"
            else:
                rows = []
            with self.subTest(change=change), self.assertRaises(ValueError):
                pipeline.run(self.bundle, "fit-calibration", rows, self.output)
        self.assertFalse(self.output.exists())

    def test_model_from_another_protocol_or_modified_record_is_rejected(self):
        model = pipeline.run(self.bundle, "fit-calibration", self.rows("calibration"), self.output)
        self.fixture.spec["min_excess_improvement_pp"] = 0.9
        other = self.fixture.register()
        with self.assertRaisesRegex(ValueError, "其他协议"):
            pipeline.run(other, "evaluate-calibration", self.rows("final_holdout"), self.output, model)
        envelope = json.loads(model.read_text(encoding="utf-8"))
        envelope["payload"] += " "
        model.write_text(json.dumps(envelope), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "checksum"):
            pipeline.verify_record(model)

    def test_attempt_reservation_keeps_failed_reports_and_refuses_replacing_inputs(self):
        report = {"protocol_sha256": self.bundle.name, "attempt_number": 1, "arms": {}}
        first = pipeline.run(self.bundle, "classify-comparison", report, self.output)
        self.assertTrue(all(item["decision"] == "NOT_ADOPTED" for item in pipeline.verify_record(first)["result"]["arms"].values()))
        self.assertEqual(first, pipeline.run(self.bundle, "classify-comparison", report, self.output))
        with self.assertRaisesRegex(ValueError, "替换失败报告"):
            pipeline.run(self.bundle, "classify-comparison", dict(report, remarks="different"), self.output)
        pipeline.run(self.bundle, "classify-comparison", dict(report, attempt_number=2), self.output)
        with self.assertRaisesRegex(ValueError, "上限"):
            pipeline.run(self.bundle, "classify-comparison", dict(report, attempt_number=3), self.output)
        self.assertEqual(2, len(list((self.output / self.bundle.name / "attempts").glob("*.json"))))

    def test_payoff_fit_uses_frozen_development_partition_only(self):
        rows = self.rows("development")
        for row in rows:
            row.update(partition="development", scenario="WIN", gross_return_pct=2)
        target = pipeline.run(self.bundle, "fit-payoffs", rows, self.output)
        self.assertIsNone(pipeline.verify_record(target)["result"]["scenarios"]["WIN"]["mean_gross_pct"])
        with self.assertRaises(ValueError):
            pipeline.run(self.bundle, "fit-payoffs", self.rows("final_holdout"), self.output)

    def test_draft_without_registered_protocol_cannot_start_or_create_run_records(self):
        with self.assertRaises(OSError):
            pipeline.run(self.fixture.root, "fit-calibration", self.rows("calibration"), self.output)
        self.assertFalse(self.output.exists())

    def test_evaluation_strata_must_match_frozen_observation_context(self):
        data = self.rows("final_holdout")
        strata = {"industry": {"value": "TEST_INDUSTRY", "source_date": "2024-01-01", "source_sha256": "a" * 64}}
        context = {"security_id": data[0]["security_id"], "observation_date": data[0]["observation_date"], "strata": strata}
        self.fixture.documents["universe"]["observation_contexts"] = [context]
        self.fixture.save_document("universe")
        bundle = self.fixture.register()
        model = pipeline.run(bundle, "fit-calibration", self.rows("calibration"), self.output)
        with self.assertRaisesRegex(ValueError, "分层信息"):
            pipeline.run(bundle, "evaluate-calibration", data, self.output, model)
        data[0]["strata"] = copy.deepcopy(strata)
        target = pipeline.run(bundle, "evaluate-calibration", data, self.output, model)
        report = pipeline.verify_record(target)["result"]
        self.assertTrue(any(item["value"] == "TEST_INDUSTRY" for item in report["strata"]))
        data[0]["strata"]["industry"]["value"] = "CHANGED"
        with self.assertRaisesRegex(ValueError, "分层信息"):
            pipeline.run(bundle, "evaluate-calibration", data, self.output, model)

    def test_new_protocol_cannot_reset_same_holdout_attempt_counter(self):
        report = {"protocol_sha256": self.bundle.name, "attempt_number": 1, "arms": {}}
        first = pipeline.run(self.bundle, "classify-comparison", report, self.output)
        arms = self.fixture.documents["variants"]["arms"]
        arms["C_KRONOS"]["parameters"]["kronos"]["model"] = "TEST_OTHER"
        arms["D_COMBINED"]["parameters"]["kronos"]["model"] = "TEST_OTHER"
        self.fixture.save_document("variants")
        other = self.fixture.register()
        with self.assertRaisesRegex(ValueError, "替换失败报告"):
            pipeline.run(other, "classify-comparison", dict(report, protocol_sha256=other.name), self.output)
        second = pipeline.run(other, "classify-comparison", dict(report, protocol_sha256=other.name, attempt_number=2), self.output)
        self.assertEqual(pipeline.verify_record(first)["request"]["family_sha256"],
                         pipeline.verify_record(second)["request"]["family_sha256"])

    def test_family_rules_cannot_be_weakened_by_registering_new_protocol(self):
        pipeline.run(self.bundle, "classify-comparison", {"protocol_sha256": self.bundle.name, "attempt_number": 1, "arms": {}}, self.output)
        self.fixture.spec["max_attempts"] = 10
        other = self.fixture.register()
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(other, "classify-comparison", {"protocol_sha256": other.name, "attempt_number": 2, "arms": {}}, self.output)

    def test_corrupted_family_policy_is_rejected_before_new_classification(self):
        report = {"protocol_sha256": self.bundle.name, "attempt_number": 1, "arms": {}}
        pipeline.run(self.bundle, "classify-comparison", report, self.output)
        path = next((self.output / "experiment-families").glob("*/policy.json"))
        envelope = json.loads(path.read_text(encoding="utf-8"))
        envelope["payload"] += " "
        path.write_text(json.dumps(envelope), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "家族记录checksum"):
            pipeline.run(self.bundle, "classify-comparison", dict(report, attempt_number=2), self.output)

    def test_registered_adoption_entry_cannot_bypass_persistent_audit(self):
        report = {"protocol_sha256": self.bundle.name, "attempt_number": 1, "arms": {}}
        with self.assertRaisesRegex(ValueError, "统一审计目录"):
            pipeline.research_adoption.evaluate_registered_bundle(self.bundle, report)
        pipeline.research_adoption.evaluate_registered_bundle(self.bundle, report, self.output)
        self.assertEqual(1, len(list((self.output / "experiment-families").glob("*/1.json"))))

    def label_setup(self, missing_execution=False, partition="calibration"):
        _, _, _, builder = label_fixture.fixture()
        self.fixture.documents["execution"]["label_builder"] = builder
        self.fixture.save_document("execution")
        for arm in ("B_CALIBRATION_EV", "D_COMBINED"):
            self.fixture.documents["variants"]["arms"][arm]["parameters"]["calibration_ev"]["calibration"]["source_labels_required"] = True
        self.fixture.save_document("variants")
        bundle = self.fixture.register()
        cases = []
        for observation in self.fixture.documents["observations"]["rows"]:
            if observation["partition"] != partition:
                continue
            _, market, execution, _ = label_fixture.fixture()
            for row, value in zip(market["bars"], observation["bar_dates"]):
                row["date"] = value
            market.update(data_cutoff=observation["bar_dates"][-1], bars_sha256=research_labels.digest(market["bars"]))
            execution["receipt"].update(observation_date=observation["observation_date"], entry_date=observation["entry_date"],
                                        exit_date=observation["label_dates"]["20"],
                                        rules_sha256=self.fixture.spec["evidence"]["execution"]["sha256"])
            execution["receipt_sha256"] = research_labels.digest(execution["receipt"])
            cases.append({"security_id": observation["security_id"], "observation_date": observation["observation_date"],
                          "market_evidence": market, "execution_evidence": None if missing_execution else execution})
        return bundle, {"partition": partition, "cases": cases}

    def test_pipeline_binds_computed_labels_and_refuses_manual_outcome_changes(self):
        bundle, payload = self.label_setup()
        data = self.rows("calibration")
        with self.assertRaisesRegex(ValueError, "要求原始标签来源"):
            pipeline.run(bundle, "fit-calibration", data, self.output)
        source = pipeline.run(bundle, "build-labels", payload, self.output)
        model = pipeline.run(bundle, "fit-calibration", data, self.output, label_record=source)
        self.assertEqual("BOUND_TO_SEALED_LABELS", pipeline.verify_record(model)["request"]["input_source_status"])
        data[0]["outcome"] = 0
        with self.assertRaisesRegex(ValueError, "原始标签不一致"):
            pipeline.run(bundle, "fit-calibration", data, self.output, label_record=source)

    def test_unknown_receipt_remains_in_label_batch_and_cannot_become_binary_loss(self):
        bundle, payload = self.label_setup(missing_execution=True)
        source = pipeline.run(bundle, "build-labels", payload, self.output)
        result = pipeline.verify_record(source)["result"]
        self.assertEqual(1, result["unknown_event_count"])
        self.assertEqual(1, len(result["labels"]))
        data = self.rows("calibration")
        data[0]["outcome"] = 0
        with self.assertRaisesRegex(ValueError, "无法判定"):
            pipeline.run(bundle, "fit-calibration", data, self.output, label_record=source)

    def test_four_result_source_fit_holdout_evaluation_and_expected_value_pipeline(self):
        scenario_config = {"scenario_definition": "RECEIPT_PAYOFF_V1", "horizon": 20,
                           "prior": {"source": "DEVELOPMENT_ONLY", "label_end": "2023-02-01",
                                     "concentrations": {key: 1 for key in ("WIN", "LOSS", "UNRESOLVED", "UNFILLED")}},
                           "bin_edges": [0, 100], "min_events": 20, "min_securities": 10, "min_months": 5}
        for arm in ("B_CALIBRATION_EV", "D_COMBINED"):
            methods = self.fixture.documents["variants"]["arms"][arm]["parameters"]["calibration_ev"]
            methods["scenarios"] = copy.deepcopy(scenario_config)
            methods["payoffs"]["slippage_treatment"] = "ADDITIONAL_ASSUMED_SLIPPAGE"
        self.fixture.save_document("variants")
        bundle, calibration_payload = self.label_setup()
        calibration_source = pipeline.run(bundle, "build-labels", calibration_payload, self.output)
        calibration_rows = self.rows("calibration")
        for row in calibration_rows:
            row.update(scenario="UNRESOLVED", partition="calibration")
        with self.assertRaisesRegex(ValueError, "原始标签来源"):
            pipeline.run(bundle, "fit-scenarios", calibration_rows, self.output)
        model = pipeline.run(bundle, "fit-scenarios", calibration_rows, self.output, label_record=calibration_source)
        same, development_payload = self.label_setup(partition="development")
        self.assertEqual(bundle, same)
        development_source = pipeline.run(bundle, "build-labels", development_payload, self.output)
        payoff_rows = self.rows("development")
        for row in payoff_rows:
            row.update(partition="development", scenario="UNRESOLVED", gross_return_pct=1.0)
        payoffs = pipeline.run(bundle, "fit-payoffs", payoff_rows, self.output, label_record=development_source)
        _, final_payload = self.label_setup(partition="final_holdout")
        final_source = pipeline.run(bundle, "build-labels", final_payload, self.output)
        final_rows = self.rows("final_holdout")
        for row in final_rows:
            row.update(scenario="UNRESOLVED", partition="final_holdout")
        report = pipeline.run(bundle, "evaluate-scenarios", final_rows, self.output, model_record=model, label_record=final_source)
        self.assertEqual(0, pipeline.verify_record(report)["result"]["scored"])
        features = [{key: row[key] for key in ("security_id", "observation_date", "label_date", "horizon", "signal")} for row in final_rows]
        estimate = pipeline.run(bundle, "estimate-expected-value", features, self.output, model_record=model, payoff_record=payoffs)
        result = pipeline.verify_record(estimate)["result"]
        self.assertIsNone(result["estimates"][0]["expected_value"]["expected_net_pct"])
        self.assertFalse(result["buy_allowed"])
        features[0]["scenario"] = "WIN"
        with self.assertRaisesRegex(ValueError, "未来结果"):
            pipeline.run(bundle, "estimate-expected-value", features, self.output, model_record=model, payoff_record=payoffs)

    def comparison_sources(self, unknown_b=False):
        self.fixture.documents["execution"]["comparison_report"] = {
            "interval_method": "SEPARATE_SECURITY_AND_MONTH_BLOCKS", "seed": 19, "resamples": 500,
            "min_events": 20, "min_securities": 10, "min_months": 5}
        self.fixture.save_document("execution")
        records = {}
        for arm in research_comparison.ARMS:
            bundle, payload = self.label_setup(partition="final_holdout")
            payload["arm_id"] = arm
            parameter_hash = research_labels.digest(self.fixture.documents["variants"]["arms"][arm]["parameters"])
            for case in payload["cases"]:
                receipt = case["execution_evidence"]["receipt"]
                receipt.update(arm_id=arm, parameters_sha256=parameter_hash)
                if arm == "B_CALIBRATION_EV":
                    receipt["exit_price"] = 10.2
                elif arm == "C_KRONOS":
                    receipt.update(status="UNFILLED", entry_price=None, exit_price=None, unfilled_reason="NOT_SELECTED")
                elif arm == "D_COMBINED":
                    receipt["exit_price"] = 10.3
                case["execution_evidence"]["receipt_sha256"] = research_labels.digest(receipt)
                observation = next(row for row in self.fixture.documents["observations"]["rows"]
                                   if row["partition"] == "final_holdout")
                levels = {observation["entry_date"]: 100, observation["label_dates"]["20"]: 101}
                case["benchmark_evidence"] = {"source_reference": "TEST_BENCHMARK", "levels": levels,
                                              "levels_sha256": research_labels.digest(levels),
                                              "membership_known_date": observation["observation_date"]}
                if arm == "B_CALIBRATION_EV" and unknown_b:
                    case["execution_evidence"] = None
            records[arm] = str(pipeline.run(bundle, "build-labels", payload, self.output))
        return bundle, records

    def test_generated_comparison_rebuilds_receipts_preserves_cash_and_is_not_adoption_evidence(self):
        bundle, records = self.comparison_sources()
        inputs = {"partition": "final_holdout", "attempt_number": 1, "arm_records": records}
        target = pipeline.run(bundle, "generate-comparison", inputs, self.output)
        result = pipeline.verify_record(target)["result"]
        self.assertAlmostEqual(1, result["comparisons"]["B_CALIBRATION_EV"]["event_mean_delta_pct"])
        self.assertEqual(1, result["comparisons"]["C_KRONOS"]["unfilled"]["candidate"])
        self.assertAlmostEqual(-0.6, result["comparisons"]["C_KRONOS"]["event_mean_delta_pct"])
        self.assertFalse(result["eligible_for_adoption"])
        self.assertEqual(target, pipeline.run(bundle, "generate-comparison", inputs, self.output))
        swapped = dict(records, B_CALIBRATION_EV=records["A_BASELINE"])
        with self.assertRaisesRegex(ValueError, "方案身份"):
            pipeline.run(bundle, "generate-comparison", dict(inputs, attempt_number=2, arm_records=swapped), self.output)

    def test_generated_comparison_keeps_unknown_receipts_in_coverage_denominator(self):
        bundle, records = self.comparison_sources(unknown_b=True)
        target = pipeline.run(bundle, "generate-comparison", {"partition": "final_holdout", "attempt_number": 1, "arm_records": records}, self.output)
        result = pipeline.verify_record(target)["result"]["comparisons"]["B_CALIBRATION_EV"]
        self.assertEqual(1, result["planned"])
        self.assertEqual(1, result["unknown_pairs"])
        self.assertEqual(0, result["coverage"])
        self.assertIsNone(result["paired_industry_excess_delta_pct"])

    def test_generated_comparison_rejects_resealed_wrong_parameter_identity(self):
        bundle, records = self.comparison_sources()
        payload = copy.deepcopy(pipeline.verify_record(records["B_CALIBRATION_EV"])["request"]["inputs"])
        source = payload["cases"][0]["execution_evidence"]
        source["receipt"]["parameters_sha256"] = "0" * 64
        source["receipt_sha256"] = research_labels.digest(source["receipt"])
        records["B_CALIBRATION_EV"] = str(pipeline.run(bundle, "build-labels", payload, self.output))
        with self.assertRaisesRegex(ValueError, "冻结参数"):
            pipeline.run(bundle, "generate-comparison", {"partition": "final_holdout", "attempt_number": 1,
                                                        "arm_records": records}, self.output)

    def test_generated_comparison_rejects_resealed_different_market(self):
        bundle, records = self.comparison_sources()
        payload = copy.deepcopy(pipeline.verify_record(records["B_CALIBRATION_EV"])["request"]["inputs"])
        market = payload["cases"][0]["market_evidence"]
        market["bars"][3]["close"] = 10.15
        market["bars_sha256"] = research_labels.digest(market["bars"])
        records["B_CALIBRATION_EV"] = str(pipeline.run(bundle, "build-labels", payload, self.output))
        with self.assertRaisesRegex(ValueError, "同一原始行情"):
            pipeline.run(bundle, "generate-comparison", {"partition": "final_holdout", "attempt_number": 1,
                                                        "arm_records": records}, self.output)

    def test_generated_comparison_rejects_resealed_different_industry_benchmark(self):
        bundle, records = self.comparison_sources()
        payload = copy.deepcopy(pipeline.verify_record(records["B_CALIBRATION_EV"])["request"]["inputs"])
        benchmark = payload["cases"][0]["benchmark_evidence"]
        benchmark["levels"][max(benchmark["levels"])] = 102
        benchmark["levels_sha256"] = research_labels.digest(benchmark["levels"])
        records["B_CALIBRATION_EV"] = str(pipeline.run(bundle, "build-labels", payload, self.output))
        with self.assertRaisesRegex(ValueError, "行业基准不一致"):
            pipeline.run(bundle, "generate-comparison", {"partition": "final_holdout", "attempt_number": 1,
                                                        "arm_records": records}, self.output)


if __name__ == "__main__":
    unittest.main()
