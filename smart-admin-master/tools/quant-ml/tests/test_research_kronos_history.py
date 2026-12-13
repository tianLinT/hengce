import copy
import json
import sys
import tempfile
import unittest
from datetime import datetime
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_kronos_history as ledger
import export_kronos_snapshot as exporter
import test_research_kronos_contract as fixture_module
from register_research_protocol import canonical, read_json


class ResearchKronosHistoryTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name) / "ledger"
        self.request, self.response = fixture_module.fixture()
        self.snapshot_path = self.make_snapshot()

    def make_snapshot(self, suffix="first", response=None):
        envelope = exporter.snapshot(self.request, response or self.response, "2024-03-22T18:00:00+08:00", "SYNTHETIC_TEST_ONLY_" + suffix)
        path = Path(self.temp.name) / (suffix + ".json")
        path.write_text(canonical(envelope), encoding="utf-8")
        return path

    def receipt(self, path=None, clock="2026-12-12T08:00:00+00:00"):
        with patch.object(ledger, "_now", return_value=datetime.fromisoformat(clock)):
            return ledger.register(self.root, path or self.snapshot_path)

    def actuals(self, count=20):
        rows = [copy.deepcopy(self.request["bars"][-1])]
        for value in self.request["prediction_dates"][:count]:
            rows.append({"date": value, "open": 11, "high": 12, "low": 10, "close": 11, "volume": 100, "amount": 1100})
        return {"schema_version": "hengce.quant.kronos-actuals.v1", "security_id": self.request["security_id"],
                "adjust_type": "forward", "volume_unit": "SHARES", "amount_unit": "CNY",
                "input_bars_sha256": ledger.digest(self.request["bars"]), "calendar_sha256": ledger.digest(self.request["calendar_sessions"]),
                "source_reference": "SYNTHETIC_TEST_ONLY", "completed_through": rows[-1]["date"],
                "bars": rows, "bars_sha256": ledger.digest(rows)}

    def diagnostic(self, source, clock="2026-12-12T08:00:00+00:00"):
        with patch.object(ledger, "_now", return_value=datetime.fromisoformat(clock)):
            return ledger.evaluate_actuals(self.request, self.response, source, {"timing_status": "POSTHOC_LOCAL_RECEIPT"})

    def test_receipt_uses_actual_local_clock_and_never_external_declared_time(self):
        item = self.receipt()
        self.assertEqual("2026-12-12T08:00:00+00:00", item["record"]["received_at"])
        self.assertEqual("POSTHOC_LOCAL_RECEIPT", item["record"]["timing_status"])
        self.assertEqual("LOCAL_UNATTESTED", item["record"]["trust_status"])
        self.assertFalse(item["record"]["forward_evidence_allowed"])
        self.assertFalse(item["record"]["formal_allowed"])
        self.assertEqual(1, len(ledger.audit(self.root)))

    def test_early_local_receipt_is_still_not_trusted_forward_evidence(self):
        item = self.receipt(clock="2024-03-22T11:00:00+00:00")
        self.assertEqual("LOCAL_RECEIPT_BEFORE_FIRST_SESSION", item["record"]["timing_status"])
        self.assertFalse(item["record"]["forward_evidence_allowed"])

    def test_duplicate_snapshot_reuses_first_receipt_and_same_request_new_paths_stays_linked(self):
        first = self.receipt()
        self.assertEqual(first, self.receipt(clock="2026-12-12T09:00:00+00:00"))
        response = copy.deepcopy(self.response)
        response["paths"][0] = copy.deepcopy(response["paths"][1])
        second = self.receipt(self.make_snapshot("rerun", response))
        self.assertEqual(first["record_sha256"], second["record"]["previous_sha256"])
        self.assertEqual(first["record_sha256"], second["record"]["prior_same_request_sha256"])
        self.assertEqual(2, len(ledger.audit(self.root)))

    def test_corrupted_receipt_and_missing_middle_sequence_fail_closed(self):
        self.receipt()
        self.receipt(self.make_snapshot("second"))
        path = self.root / "receipts/00000001.json"
        body = read_json(path)
        body["record"]["forward_evidence_allowed"] = True
        path.write_text(canonical(body), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "checksum"):
            ledger.history(self.root)
        path.unlink()
        with self.assertRaisesRegex(ValueError, "序号缺失"):
            ledger.history(self.root)

    def test_corrupted_snapshot_and_write_lock_do_not_get_repaired_automatically(self):
        self.receipt()
        file = next((self.root / "snapshots").glob("*.json"))
        envelope = read_json(file)
        envelope["payload"] += " "
        file.write_text(canonical(envelope), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "快照checksum"):
            ledger.audit(self.root)
        (self.root / ".write.lock").write_text("TEST_EXISTING_LOCK", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "写入锁"):
            self.receipt()
        self.assertTrue((self.root / ".write.lock").exists())

    def test_clock_regression_stops_new_receipt(self):
        self.receipt(clock="2026-12-12T09:00:00+00:00")
        with self.assertRaisesRegex(ValueError, "时钟倒退"):
            self.receipt(self.make_snapshot("second"), clock="2026-12-12T08:00:00+00:00")
        self.assertEqual(1, len(ledger.audit(self.root)))

    def test_history_paginates_and_filters_without_hiding_full_chain_audit(self):
        self.receipt()
        self.receipt(self.make_snapshot("second"))
        latest = ledger.history(self.root, security_id=1, limit=1)
        self.assertEqual(2, latest["records"][0]["record"]["sequence"])
        older = ledger.history(self.root, before_sequence=latest["next_before_sequence"], limit=1)
        self.assertEqual(1, older["records"][0]["record"]["sequence"])
        self.assertEqual([], ledger.history(self.root, security_id=2)["records"])
        with self.assertRaises(ValueError):
            ledger.history(self.root, limit=1001)

    def test_complete_actuals_report_errors_interval_and_zero_direction_tie_not_win(self):
        report = self.diagnostic(self.actuals())
        for row in report["horizons"]:
            self.assertEqual("MATURE_DESCRIPTIVE_ONLY", row["status"])
            self.assertAlmostEqual(10, row["actual_return_pct"])
            self.assertAlmostEqual(10, row["median_error_pp"])
            self.assertAlmostEqual(10, row["flat_baseline_error_pp"])
            self.assertIsNone(row["direction_match"])
            self.assertFalse(row["p05_p95_contains_actual"])
        self.assertFalse(report["forward_evidence_allowed"])
        self.assertFalse(report["buy_allowed"])

    def test_missing_intermediate_day_never_shifts_frozen_t20_or_counts_as_loss(self):
        source = self.actuals()
        source["bars"].pop(1)
        source["bars_sha256"] = ledger.digest(source["bars"])
        report = self.diagnostic(source)
        for row in report["horizons"]:
            self.assertEqual("MISSING_ACTUAL_BARS", row["status"])
            self.assertEqual(self.request["prediction_dates"][row["horizon"] - 1], row["label_date"])
            self.assertIsNone(row["direction_match"])
            self.assertIsNone(row["actual_return_pct"])
        self.assertEqual(19, report["horizons"][-1]["observed_bars"])

    def test_waiting_for_calendar_and_waiting_for_data_are_distinct(self):
        source = self.actuals(10)
        completed = source["completed_through"]
        early = self.diagnostic(source, clock=completed + "T08:00:00+00:00")
        self.assertEqual("WAITING_CALENDAR_MATURITY", early["horizons"][-1]["status"])
        later = self.diagnostic(source)
        self.assertEqual("WAITING_ACTUAL_DATA", later["horizons"][-1]["status"])
        self.assertEqual(10, len(later["horizons"][-1]["unavailable_mature_dates"]))

    def test_mixed_units_calendar_revised_anchor_and_intraday_actuals_are_rejected(self):
        for key, value in (("volume_unit", "LOTS"), ("calendar_sha256", "0" * 64), ("input_bars_sha256", "0" * 64)):
            source = self.actuals()
            source[key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                self.diagnostic(source)
        source = self.actuals()
        source["bars"][0]["amount"] += 1
        source["bars_sha256"] = ledger.digest(source["bars"])
        with self.assertRaisesRegex(ValueError, "锚点被修订"):
            self.diagnostic(source)
        source = self.actuals(1)
        with self.assertRaisesRegex(ValueError, "尚未收盘"):
            self.diagnostic(source, clock=source["completed_through"] + "T06:00:00+00:00")

    def test_evaluation_sources_are_sealed_and_reused_without_overwriting_receipts(self):
        self.receipt()
        source = self.actuals()
        path = Path(self.temp.name) / "actuals.json"
        path.write_text(canonical(source), encoding="utf-8")
        with patch.object(ledger, "_now", return_value=datetime.fromisoformat("2026-12-12T08:00:00+00:00")):
            first = ledger.evaluate(self.root, 1, path)
            self.assertEqual(first, ledger.evaluate(self.root, 1, path))
            source["source_reference"] = "SYNTHETIC_REVISED_SOURCE"
            path.write_text(canonical(source), encoding="utf-8")
            second = ledger.evaluate(self.root, 1, path)
        self.assertNotEqual(first, second)
        self.assertTrue(first.exists())
        self.assertEqual(1, len(ledger.audit(self.root)))
        envelope = read_json(first)
        body = json.loads(envelope["payload"])
        self.assertEqual(ledger.digest(body), envelope["payload_sha256"])
        receipt = json.loads(body["receipt_json"])
        self.assertEqual(body["inputs"]["receipt_sha256"], receipt["record_sha256"])
        self.assertEqual(body["inputs"]["snapshot_sha256"], receipt["record"]["snapshot_sha256"])
        self.assertEqual("SYNTHETIC_TEST_ONLY", json.loads(body["actuals_json"])["source_reference"])

    def test_evaluation_rejects_clock_before_latest_receipt(self):
        self.receipt()
        path = Path(self.temp.name) / "actuals.json"
        path.write_text(canonical(self.actuals()), encoding="utf-8")
        with patch.object(ledger, "_now", return_value=datetime.fromisoformat("2026-12-11T08:00:00+00:00")):
            with self.assertRaisesRegex(ValueError, "时钟早于"):
                ledger.evaluate(self.root, 1, path)

    def test_browser_evaluation_fixtures_preserve_float_bytes_and_recompute_status(self):
        root = Path(__file__).resolve().parents[3] / "smart-admin-web-javascript/test/fixtures"
        snapshot = read_json(root / "kronos-snapshot.synthetic.json")
        _, request, response = ledger.verify_snapshot(snapshot)
        for name in ("kronos-evaluation.synthetic.json", "kronos-evaluation-complete.synthetic.json"):
            envelope = read_json(root / name)
            body = json.loads(envelope["payload"])
            self.assertEqual("hengce.quant.kronos-local-evaluation.v2", body["schema_version"])
            self.assertEqual(ledger.digest(body), envelope["payload_sha256"])
            source = json.loads(body["actuals_json"])
            self.assertEqual(ledger.digest(source["bars"]), ledger.checksum(body["actual_bars_json"].encode("utf-8")))
            self.assertIn("11.0", body["actual_bars_json"])
            receipt = json.loads(body["receipt_json"])["record"]
            clock = body["result"]["as_of_completed_local_day"] + "T08:00:00+00:00"
            with patch.object(ledger, "_now", return_value=datetime.fromisoformat(clock)):
                self.assertEqual(body["result"], ledger.evaluate_actuals(request, response, source, receipt))


if __name__ == "__main__":
    unittest.main()
