import copy
import importlib.util
import json
import tempfile
import unittest
from datetime import date, timedelta
from pathlib import Path

MODULE = Path(__file__).resolve().parents[1] / "register_research_protocol.py"
LOADER = importlib.util.spec_from_file_location("research_protocol", MODULE)
protocol = importlib.util.module_from_spec(LOADER)
LOADER.loader.exec_module(protocol)


class ResearchProtocolTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.spec = {
            "schema_version": protocol.SCHEMA, "research_only": True, "final_holdout_unseen": True,
            "name": "TEST_ONLY", "owner": "test", "baseline_version": "fixture-version",
            "success_definition": "each horizon net industry excess > 0", "tie_policy": "not success",
            "unresolved_policy": "mark unresolved", "missing_data_policy": "exclude and report",
            "benchmark_definition": "point-in-time industry peers", "signal_deduplication": "security/date",
            "pretraining_overlap_policy": "unknown excluded from independent evidence",
            "stopping_rule": "stop on material harm or max attempts",
            "arms": ["A_BASELINE", "B_CALIBRATION_EV", "C_KRONOS", "D_COMBINED"],
            "horizons": [5, 10, 20], "primary_metric": "COST_ADJUSTED_INDUSTRY_EXCESS",
            "entry_policy": "NEXT_EXECUTABLE_BAR", "split_policy": "CHRONOLOGICAL_WITH_LABEL_PURGE",
            "decision_if_inconclusive": "NOT_ADOPTED", "min_excess_improvement_pp": 0.5,
            "max_drawdown_worsening_pp": 0, "max_tail_loss_worsening_pp": 0,
            "max_turnover_increase_pp": 0, "max_coverage_drop_pp": 0, "min_brier_improvement": 0.01,
            "round_trip_cost_pct": 0.3, "slippage_pct": 0.1, "min_events_per_arm": 20,
            "min_securities_per_arm": 10, "min_rolling_windows": 3, "max_attempts": 2,
            "uncertainty_method": "PAIRED_SECURITY_MONTH_BLOCK",
            "non_execution_policy": "REPORT_UNFILLED_AND_CASH",
            "partitions": {
                "development": {"start": "2022-01-01", "end": "2023-01-01", "label_end": "2023-02-01"},
                "calibration": {"start": "2023-03-01", "end": "2024-01-01", "label_end": "2024-02-01"},
                "final_holdout": {"start": "2024-03-01", "end": "2025-01-01", "label_end": "2025-02-01"},
            }, "evidence": {},
        }
        sessions = []
        current = date(2022, 1, 1)
        while current <= date(2025, 2, 1):
            if current.weekday() < 5:
                sessions.append(current.isoformat())
            current += timedelta(days=1)
        rows = []
        for partition, start in (("development", "2022-01-03"), ("calibration", "2023-03-01"),
                                 ("final_holdout", "2024-03-01")):
            index = sessions.index(start)
            bars = sessions[index:index + 21]
            rows.append({"security_id": 1, "partition": partition, "observation_date": start,
                         "input_cutoff": start, "bar_dates": bars, "entry_date": bars[1],
                         "label_dates": {str(h): bars[h] for h in (5, 10, 20)}})
        self.documents = {
            "baseline": {"version": "fixture-version", "parameters": {"top_n": 10}},
            "variants": {"arms": {}},
            "universe": {"population_policy": "HISTORICAL_INCLUDING_DELISTED",
                         "securities": [{"security_id": 1, "listed_date": "2000-01-01", "delisted_date": None}],
                         "status_evidence": [{"security_id": 1, "reliable": True,
                                              "effective_start_date": "2000-01-01", "effective_end_date": None,
                                              "source_published_date": "2000-01-01", "listed": True, "st": False,
                                              "source_reference": "TEST FIXTURE", "source_sha256": "a" * 64}]},
            "calendar": {"sessions": sessions},
            "observations": {"mode": "HISTORICAL_COMPLETE_LABELS", "data_cutoff": "2025-02-01", "rows": rows},
            "execution": {"entry_policy": self.spec["entry_policy"],
                          "non_execution_policy": self.spec["non_execution_policy"],
                          "round_trip_cost_pct": 0.3, "slippage_pct": 0.1,
                          "label_policy": "NTH_HOLDING_BAR_CLOSE_FROM_ENTRY_OPEN",
                          "constraints": {"top_n": 10}, "fee_components": "TEST FIXTURE costs",
                          "unfilled_policy": "cash", "tail_loss_definition": "test percentile",
                          "turnover_definition": "test traded value / equity"},
        }
        for key in protocol.EVIDENCE_KEYS:
            self.documents[key].update(schema_version=protocol.EVIDENCE_SCHEMA, source="TEST FIXTURE")
        for key in ("baseline", "execution", "observations"):
            self.save_document(key)
        params = {"A_BASELINE": {"top_n": 10}, "B_CALIBRATION_EV": {"calibration_ev": {"method": "TEST_ONLY"}},
                  "C_KRONOS": {"kronos": {"model": "TEST_ONLY"}},
                  "D_COMBINED": {"calibration_ev": {"method": "TEST_ONLY"}, "kronos": {"model": "TEST_ONLY"}}}
        methods = dict(zip(self.spec["arms"], ("BASELINE", "CALIBRATION_EV", "KRONOS", "CALIBRATION_EV_KRONOS")))
        for arm in self.spec["arms"]:
            self.documents["variants"]["arms"][arm] = {
                "baseline_sha256": self.spec["evidence"]["baseline"]["sha256"],
                "observations_sha256": self.spec["evidence"]["observations"]["sha256"],
                "execution_sha256": self.spec["evidence"]["execution"]["sha256"],
                "method": methods[arm], "parameters": params[arm], "status": "SPECIFIED"}
        for key in protocol.EVIDENCE_KEYS[1:]:
            self.save_document(key)

    def save_document(self, key):
        data = json.dumps(self.documents[key]).encode("utf-8")
        (self.root / key).write_bytes(data)
        self.spec["evidence"][key] = {"path": key, "sha256": protocol.checksum(data)}
        if key in ("baseline", "observations", "execution"):
            arms = self.documents["variants"]["arms"]
            for arm in arms.values():
                arm[key + "_sha256"] = self.spec["evidence"][key]["sha256"]
            if arms:
                self.save_document("variants")

    def register(self, spec=None):
        path = self.root / "spec.json"
        path.write_text(json.dumps(self.spec if spec is None else spec), encoding="utf-8")
        return protocol.register(path, self.root / "bundles")

    def test_repeated_registration_does_not_change_original_record(self):
        target = self.register()
        before = (target / "protocol.json").read_bytes()
        self.assertEqual(target, self.register())
        self.assertEqual(before, (target / "protocol.json").read_bytes())
        self.assertEqual("fixture-version", protocol.verify(target)["baseline_version"])

    def test_changed_threshold_produces_separate_protocol(self):
        first = self.register()
        self.spec["min_excess_improvement_pp"] = 0.7
        self.assertNotEqual(first, self.register())
        protocol.verify(first)

    def test_sealed_evidence_survives_source_changes_but_new_registration_refuses(self):
        target = self.register()
        (self.root / "baseline").write_text("changed", encoding="utf-8")
        protocol.verify(target)
        with self.assertRaisesRegex(ValueError, "checksum"):
            self.register()

    def test_rejects_modified_protocol_or_evidence(self):
        target = self.register()
        path = target / "protocol.json"
        envelope = json.loads(path.read_text(encoding="utf-8"))
        envelope["payload"] = envelope["payload"].replace("fixture-version", "other-version")
        path.write_text(json.dumps(envelope), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "checksum"):
            protocol.verify(target)
        # Recreate is deliberately refused rather than overwriting the damaged record.
        with self.assertRaises(ValueError):
            self.register()

    def test_rejects_modified_snapshot(self):
        target = self.register()
        (target / "evidence" / "observations.snapshot").write_bytes(b"tampered")
        with self.assertRaisesRegex(ValueError, "checksum"):
            protocol.verify(target)

    def test_label_overlap_and_used_holdout_are_rejected(self):
        spec = copy.deepcopy(self.spec)
        spec["partitions"]["calibration"]["start"] = "2023-02-01"
        with self.assertRaisesRegex(ValueError, "标签重叠"):
            protocol.validate(spec)
        self.spec["final_holdout_unseen"] = False
        with self.assertRaisesRegex(ValueError, "已查看"):
            self.register()

    def test_missing_thresholds_nan_and_boolean_counts_cannot_register(self):
        for key, value in (("min_excess_improvement_pp", None), ("round_trip_cost_pct", float("nan")),
                           ("min_events_per_arm", True), ("max_drawdown_worsening_pp", -1)):
            spec = copy.deepcopy(self.spec)
            spec[key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                protocol.validate(spec)

    def test_duplicate_json_keys_are_not_silently_overridden(self):
        path = self.root / "duplicate.json"
        path.write_text('{"research_only": true, "research_only": false}', encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "重复JSON"):
            protocol.read_json(path)

    def test_shipped_draft_cannot_create_a_registered_experiment(self):
        template = MODULE.parent / "research-protocol.template.json"
        with self.assertRaisesRegex(ValueError, "已查看或未声明"):
            protocol.register(template, self.root / "bundles")
        self.assertFalse((self.root / "bundles").exists())

    def test_hash_correct_but_semantically_invalid_evidence_is_rejected(self):
        changes = [
            ("baseline", lambda doc: doc.update(scope="STRATEGY_VERSION_ROW_ONLY_REQUIRES_SCORING_CONFIG_AUDIT"), "导出草稿"),
            ("universe", lambda doc: doc.update(delisting_dates_reviewed=False), "退市日期仍待审核"),
            ("baseline", lambda doc: doc.update(version="different"), "基线版本"),
            ("variants", lambda doc: doc["arms"]["A_BASELINE"].update(parameters={"top_n": 99}), "原始基线"),
            ("variants", lambda doc: doc["arms"]["C_KRONOS"].update(baseline_sha256="0" * 64), "共同基线"),
            ("execution", lambda doc: doc.update(round_trip_cost_pct=0.01), "成交证据"),
            ("universe", lambda doc: doc["securities"][0].update(listed_date="2023-01-01"), "上市前"),
            ("observations", lambda doc: doc["rows"][0].update(input_cutoff="2022-01-04"), "输入截止"),
            ("observations", lambda doc: doc["rows"][0]["label_dates"].update({"20": "2022-01-23"}), "第N根"),
            ("observations", lambda doc: doc["rows"].append(copy.deepcopy(doc["rows"][0])), "重复"),
            ("observations", lambda doc: doc["rows"][0].update(return_pct=99), "不接受留出收益"),
            ("observations", lambda doc: doc.update(data_cutoff="2023-01-01"), "标签未成熟"),
        ]
        original = copy.deepcopy(self.documents)
        for key, change, message in changes:
            with self.subTest(message=message):
                self.documents = copy.deepcopy(original)
                for name in protocol.EVIDENCE_KEYS:
                    self.save_document(name)
                change(self.documents[key])
                self.save_document(key)  # Recalculate hash: failure must be from semantic validation.
                with self.assertRaisesRegex(ValueError, message):
                    self.register()
                self.assertFalse((self.root / "bundles").exists())

    def test_suspension_gap_uses_actual_bars_instead_of_calendar_offset(self):
        row = self.documents["observations"]["rows"][0]
        sessions = self.documents["calendar"]["sessions"]
        # Omit a genuine session as a synthetic suspension: holding bars must move later.
        row["bar_dates"] = [sessions[0]] + sessions[2:22]
        row["entry_date"] = row["bar_dates"][1]
        row["label_dates"] = {str(h): row["bar_dates"][h] for h in (5, 10, 20)}
        self.save_document("observations")
        protocol.verify(self.register())

    def test_four_arms_cannot_change_shared_samples_costs_or_combined_parameters(self):
        original = copy.deepcopy(self.documents["variants"])
        for field in ("observations_sha256", "execution_sha256"):
            self.documents["variants"] = copy.deepcopy(original)
            self.documents["variants"]["arms"]["C_KRONOS"][field] = "0" * 64
            self.save_document("variants")
            with self.assertRaisesRegex(ValueError, "共同证据"):
                self.register()
        self.documents["variants"] = copy.deepcopy(original)
        self.documents["variants"]["arms"]["D_COMBINED"]["parameters"]["kronos"]["model"] = "OTHER"
        self.save_document("variants")
        with self.assertRaisesRegex(ValueError, "冻结单项参数"):
            self.register()

    def test_reliable_flag_without_publication_evidence_cannot_register(self):
        self.documents["universe"].pop("status_evidence")
        self.save_document("universe")
        with self.assertRaisesRegex(ValueError, "状态公告时间"):
            self.register()

    def test_status_published_after_input_cutoff_is_not_point_in_time_evidence(self):
        self.documents["universe"]["status_evidence"][0]["source_published_date"] = "2025-01-01"
        self.save_document("universe")
        with self.assertRaisesRegex(ValueError, "当时已公开"):
            self.register()

    def test_conflicting_published_status_is_not_silently_ignored(self):
        status = copy.deepcopy(self.documents["universe"]["status_evidence"][0])
        status["st"] = True
        self.documents["universe"]["status_evidence"].append(status)
        self.save_document("universe")
        with self.assertRaisesRegex(ValueError, "冲突"):
            self.register()

    def test_weekend_bar_and_label_crossing_partition_boundary_are_rejected(self):
        row = self.documents["observations"]["rows"][0]
        row["bar_dates"][1] = "2022-01-08"
        row["bar_dates"].sort()
        self.save_document("observations")
        with self.assertRaisesRegex(ValueError, "交易日历"):
            self.register()
        row["bar_dates"].remove("2022-01-08")
        sessions = self.documents["calendar"]["sessions"]
        row["bar_dates"] = [sessions[0]] + sessions[280:300]
        row["entry_date"] = row["bar_dates"][1]
        row["label_dates"] = {str(h): row["bar_dates"][h] for h in (5, 10, 20)}
        self.save_document("observations")
        with self.assertRaisesRegex(ValueError, "越过冻结截止"):
            self.register()


if __name__ == "__main__":
    unittest.main()
