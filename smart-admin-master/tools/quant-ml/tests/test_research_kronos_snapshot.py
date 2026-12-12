import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import export_kronos_snapshot as exporter
import test_research_kronos_contract as fixture_module
from register_research_protocol import canonical, checksum, read_json


class ResearchKronosSnapshotTest(unittest.TestCase):
    def test_snapshot_contains_original_paths_and_no_model_execution_or_approval(self):
        request, response = fixture_module.fixture()
        envelope = exporter.snapshot(request, response, "2024-04-01T18:00:00+08:00", "SYNTHETIC_TEST_ONLY")
        self.assertEqual(checksum(envelope["payload"].encode("utf-8")), envelope["payload_sha256"])
        body = json.loads(envelope["payload"])
        self.assertEqual(response, json.loads(body["response_json"]))
        self.assertEqual("EXTERNAL_UNVERIFIED", body["source_status"])
        self.assertEqual("STRUCTURAL_CHECK_ONLY", body["validation_status"])
        self.assertFalse(body["formal_allowed"])
        self.assertFalse(body["buy_allowed"])

    def test_rejects_missing_timezone_future_or_time_before_cutoff(self):
        for value in ("2024-04-01T18:00:00", "2099-04-01T18:00:00Z", "2024-01-01T18:00:00+08:00", "2024-04-01 18:00:00+08:00"):
            request, response = fixture_module.fixture()
            with self.subTest(value=value), self.assertRaises(ValueError):
                exporter.snapshot(request, response, value, "SYNTHETIC_TEST_ONLY")

    def test_export_reuses_identity_and_refuses_overwritten_file(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            request, response = fixture_module.fixture()
            for name, content in (("request", request), ("response", response)):
                (root / (name + ".json")).write_text(canonical(content), encoding="utf-8")
            args = (root / "request.json", root / "response.json", root / "sealed", "2024-04-01T18:00:00+08:00", "SYNTHETIC_TEST_ONLY")
            target = exporter.export(*args)
            self.assertEqual(target, exporter.export(*args))
            envelope = read_json(target)
            envelope["payload"] += " "
            target.write_text(canonical(envelope), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "拒绝覆盖"):
                exporter.export(*args)

    def test_rejects_average_only_and_wrong_request_hash(self):
        request, response = fixture_module.fixture()
        response["paths"] = response["paths"][:1]
        with self.assertRaises(ValueError):
            exporter.snapshot(request, response, "2024-04-01T18:00:00+08:00", "SYNTHETIC_TEST_ONLY")
        request, response = fixture_module.fixture()
        request["seed"] += 1
        with self.assertRaises(ValueError):
            exporter.snapshot(request, response, "2024-04-01T18:00:00+08:00", "SYNTHETIC_TEST_ONLY")

    def test_browser_golden_fixture_matches_python_raw_json_and_response_contract(self):
        path = Path(__file__).resolve().parents[3] / "smart-admin-web-javascript/test/fixtures/kronos-snapshot.synthetic.json"
        envelope = read_json(path)
        body = json.loads(envelope["payload"])
        request, response = fixture_module.fixture()
        self.assertEqual(request, json.loads(body["request_json"]))
        self.assertEqual(response, json.loads(body["response_json"]))
        self.assertEqual(checksum(body["request_json"].encode("utf-8")), response["request_sha256"])
        self.assertEqual(checksum(envelope["payload"].encode("utf-8")), envelope["payload_sha256"])
        self.assertIn("SYNTHETIC", body["source_reference"])


if __name__ == "__main__":
    unittest.main()
