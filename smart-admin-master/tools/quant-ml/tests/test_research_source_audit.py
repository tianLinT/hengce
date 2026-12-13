"""Synthetic source declarations are deliberately never authenticated."""

import copy
import json
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_pipeline as pipeline
import research_portfolio as portfolio
import research_source_audit as audit
import test_research_industry_benchmark as benchmark_fixture
import test_research_portfolio as portfolio_fixture
import test_research_portfolio_validation as windows_fixture
import test_research_protocol as protocol_fixture


def policy():
    return {"schema_version": "hengce.quant.portfolio-source-audit-policy.v1",
            "binding_policy": "NORMALIZED_JSON_CONTENT_AND_DECLARED_ORIGIN",
            "components": {name: {"provider_id": "SYNTHETIC_ONLY", "dataset_id": "SYNTHETIC_" + name,
                                   "adapter_sha256": "a" * 64} for name in audit.COMPONENTS}}


def manifest(spec, evidence, payload):
    documents = audit.sources(payload)
    identities = {name: audit.digest(source) if source is not None else None for name, source in documents.items()}
    dates = sorted({row["date"] for row in payload["market"]["rows"]})
    entries = {}
    for name, source in documents.items():
        if source is None:
            continue
        raw = json.dumps(source, ensure_ascii=False, indent=2, allow_nan=False)
        entries[name] = dict(evidence["execution"]["portfolio_source_audit"]["components"][name],
                             normalized_document_json=raw, normalized_document_sha256=audit.checksum(raw.encode("utf-8")),
                             declared_published_at=dates[-1] + "T07:00:00Z", declared_received_at=dates[-1] + "T07:01:00Z",
                             period_start=dates[0], period_end=dates[-1])
    payload["source_provenance"] = {"schema_version": "hengce.quant.portfolio-source-manifest.v1",
                                     "protocol_sha256": audit.digest(spec), "source_set_sha256": audit.digest(identities), "components": entries}


class ResearchSourceAuditTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        self.spec, self.evidence = self.fixture.spec, self.fixture.documents
        self.spec["benchmark_definition"] = benchmark_fixture.benchmark.DEFINITION
        self.evidence["execution"]["portfolio_ledger"] = portfolio_fixture.config()
        self.evidence["execution"]["portfolio_benchmark"] = benchmark_fixture.benchmark_config()
        self.evidence["execution"]["portfolio_source_audit"] = policy()
        self.fixture.save_document("execution")
        self.payload = portfolio_fixture.fixture_payload(self.spec, self.evidence)
        benchmark_fixture.attach_source(self.payload, self.evidence)
        self.sessions = sorted({row["date"] for row in self.payload["market"]["rows"]})
        manifest(self.spec, self.evidence, self.payload)

    def audit(self):
        return audit.audit(self.spec, self.evidence, self.payload, self.sessions)

    def codes(self, report, name="market"):
        return {row["code"] for row in report["components"][name]["issues"]}

    def test_complete_normalized_bindings_never_authenticate_or_allow_adoption(self):
        report = portfolio.generate(self.spec, self.evidence, self.payload)
        review = report["source_audit"]
        self.assertEqual("NORMALIZED_BINDINGS_CHECKED_ONLY", review["status"])
        self.assertEqual(7, review["checked_normalized_bindings"])
        self.assertEqual(7, review["expected_components"])
        self.assertEqual("NOT_AUTHENTICATED", review["source_authenticity"])
        for key in ("trusted_timestamp", "adapter_execution_verified", "formal_allowed", "buy_allowed", "eligible_for_adoption"):
            self.assertIs(False, review[key])
        self.assertEqual({"ORIGINAL_CAPTURE_NOT_REVIEWED", "SOURCE_AND_CLOCK_NOT_AUTHENTICATED", "E0_VISIBILITY_NOT_AUDITED_HERE"},
                         {row["code"] for row in review["issues"]})
        self.assertAlmostEqual(.8785, report["arms"]["A_BASELINE"]["risk"]["total_return_pct"])
        self.assertFalse(report["eligible_for_adoption"])

    def test_unregistered_or_missing_manifest_keeps_all_seven_gaps(self):
        del self.payload["source_provenance"]
        missing = self.audit()
        self.assertEqual("PROVENANCE_GAPS", missing["status"])
        self.assertEqual(7, len(missing["components"]))
        self.assertTrue(all(self.codes(missing, name) == {"MANIFEST_MISSING"} for name in audit.COMPONENTS))
        del self.evidence["execution"]["portfolio_source_audit"]
        result = self.audit()
        self.assertEqual("NOT_CONFIGURED", result["status"])
        self.assertEqual(0, result["checked_normalized_bindings"])
        self.assertTrue(all("POLICY_NOT_REGISTERED" in self.codes(result, name) for name in audit.COMPONENTS))

    def test_missing_component_or_actual_source_is_retained_not_replaced(self):
        del self.payload["source_provenance"]["components"]["arms.C_KRONOS"]
        result = self.audit()
        self.assertEqual(6, result["checked_normalized_bindings"])
        self.assertEqual({"ENTRY_MISSING"}, self.codes(result, "arms.C_KRONOS"))
        del self.payload["industry_benchmark"]
        manifest(self.spec, self.evidence, self.payload)
        result = self.audit()
        self.assertEqual({"SOURCE_MISSING", "ENTRY_MISSING"}, self.codes(result, "industry_benchmark"))
        self.assertEqual(7, len(result["components"]))

    def test_wrong_protocol_set_hash_or_unknown_component_blocks_entire_manifest(self):
        original = copy.deepcopy(self.payload["source_provenance"])
        for field in ("protocol_sha256", "source_set_sha256", "schema_version"):
            self.payload["source_provenance"] = copy.deepcopy(original)
            self.payload["source_provenance"][field] = "0" * 64
            result = self.audit()
            self.assertEqual(0, result["checked_normalized_bindings"])
            self.assertEqual({"MANIFEST_BINDING_INVALID"}, self.codes(result))
        self.payload["source_provenance"] = original
        self.payload["source_provenance"]["components"]["WINNER_ONLY"] = {}
        self.assertEqual(0, self.audit()["checked_normalized_bindings"])

    def test_archive_hash_is_raw_utf8_but_formatting_can_differ(self):
        entry = self.payload["source_provenance"]["components"]["market"]
        entry["normalized_document_json"] += "\n"
        self.assertEqual({"ARCHIVE_HASH_MISMATCH"}, self.codes(self.audit()))
        entry["normalized_document_sha256"] = audit.checksum(entry["normalized_document_json"].encode("utf-8"))
        self.assertEqual(7, self.audit()["checked_normalized_bindings"])

    def test_matching_self_hash_does_not_hide_changed_content_or_numeric_type(self):
        entry = self.payload["source_provenance"]["components"]["market"]
        original = copy.deepcopy(self.payload["market"])
        for value in (True, 10.0, 11):
            changed = copy.deepcopy(original)
            changed["rows"][0]["open"] = value
            entry["normalized_document_json"] = audit.canonical(changed)
            entry["normalized_document_sha256"] = audit.checksum(entry["normalized_document_json"].encode("utf-8"))
            self.assertIn("ARCHIVE_SOURCE_MISMATCH", self.codes(self.audit()))

    def test_invalid_or_duplicate_json_cannot_pass_by_self_hashing(self):
        entry = self.payload["source_provenance"]["components"]["market"]
        for raw in ('{"x":1,"x":2}', '{"x":NaN}', '{"x":1e999}', '[1,2]', 'file:///local/export.json'):
            entry["normalized_document_json"] = raw
            entry["normalized_document_sha256"] = audit.checksum(raw.encode("utf-8"))
            self.assertIn("ARCHIVE_JSON_INVALID", self.codes(self.audit()))

    def test_provider_dataset_adapter_and_self_claimed_trust_do_not_pass(self):
        entries = self.payload["source_provenance"]["components"]
        original = copy.deepcopy(entries["market"])
        for key in ("provider_id", "dataset_id", "adapter_sha256"):
            entries["market"] = dict(original, **{key: "UNREGISTERED"})
            self.assertEqual({"ORIGIN_NOT_REGISTERED"}, self.codes(self.audit()))
        entries["market"] = dict(original, authenticated=True)
        self.assertEqual({"ENTRY_FIELDS_INVALID"}, self.codes(self.audit()))
        self.payload["source_provenance"]["trusted_timestamp"] = True
        self.assertEqual(0, self.audit()["checked_normalized_bindings"])

    def test_period_and_declaration_time_conflicts_are_separate_gaps(self):
        entries = self.payload["source_provenance"]["components"]
        original = copy.deepcopy(entries["market"])
        entries["market"]["period_start"] = "2000-01-01"
        self.assertEqual({"PERIOD_MISMATCH"}, self.codes(self.audit()))
        for key, value in (("declared_published_at", self.sessions[-1] + "T06:59:59Z"),
                           ("declared_received_at", self.sessions[-1] + "T06:59:59Z"),
                           ("declared_received_at", self.sessions[-1] + "T15:01:00+08:00"),
                           ("declared_published_at", "2024-02-30T07:00:00Z")):
            entries["market"] = dict(original, **{key: value})
            self.assertEqual({"DECLARED_TIME_INVALID"}, self.codes(self.audit()))
        self.payload["market"]["data_cutoff"] = "2025-01-01"
        manifest(self.spec, self.evidence, self.payload)
        self.assertEqual({"DECLARED_TIME_INVALID"}, self.codes(self.audit()))

    def test_per_document_and_total_archive_bounds_are_explicit(self):
        entry = self.payload["source_provenance"]["components"]["market"]
        with patch.object(audit, "MAX_DOCUMENT_BYTES", 10):
            result = self.audit()
            self.assertEqual(0, result["checked_normalized_bindings"])
            self.assertIn("ARCHIVE_SIZE_UNSUPPORTED", self.codes(result))
        with patch.object(audit, "MAX_TOTAL_BYTES", 10):
            self.assertEqual({"ARCHIVE_SIZE_UNSUPPORTED"}, self.codes(self.audit()))
        entry["normalized_document_json"] = "\ud800"
        self.assertIn("ARCHIVE_SIZE_UNSUPPORTED", self.codes(self.audit()))

    def test_policy_must_cover_all_sources_with_bounded_registered_origin(self):
        for change in (lambda value: value["components"].pop("arms.D_COMBINED"),
                       lambda value: value.update(authenticated=True),
                       lambda value: value["components"]["market"].update(adapter_sha256="invalid"),
                       lambda value: value["components"]["market"].update(provider_id=" untrimmed ")):
            invalid = policy()
            change(invalid)
            with self.assertRaises(ValueError):
                audit.validate_policy(invalid)

    def test_changed_ledger_input_is_reported_even_if_rows_resealed(self):
        self.payload["market"]["rows"][1]["close"] = 11
        portfolio_fixture.reseal(self.payload)
        result = portfolio.generate(self.spec, self.evidence, self.payload)
        self.assertEqual("PROVENANCE_GAPS", result["source_audit"]["status"])
        self.assertIn("MANIFEST_BINDING_INVALID", self.codes(result["source_audit"]))
        self.assertAlmostEqual(.8785, result["arms"]["A_BASELINE"]["risk"]["total_return_pct"])


class RegisteredSourceAuditTest(unittest.TestCase):
    def setUp(self):
        self.fixture = protocol_fixture.ResearchProtocolTest()
        self.fixture.setUp()
        self.addCleanup(self.fixture.doCleanups)
        windows_fixture.configure(self.fixture)
        self.fixture.documents["execution"]["portfolio_source_audit"] = policy()
        self.fixture.save_document("execution")

    def test_all_windows_seal_source_gaps_and_never_authenticate_complete_bindings(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        inputs = windows_fixture.payload(spec, evidence)
        for source in inputs["scope_inputs"].values():
            manifest(spec, evidence, source)
        del inputs["scope_inputs"]["rolling_2"]["source_provenance"]["components"]["corporate_actions"]
        run = pipeline.run(bundle, "build-portfolio-validation", inputs, self.fixture.root / "runs")
        result = pipeline.verify_record(run)["result"]
        self.assertEqual("PROVENANCE_GAPS", result["scopes"]["rolling_2"]["report"]["source_audit"]["status"])
        self.assertEqual("NORMALIZED_BINDINGS_CHECKED_ONLY", result["scopes"]["rolling_1"]["report"]["source_audit"]["status"])
        self.assertTrue(all(arm["decision"] == "NOT_ADOPTED" and "SOURCES_NOT_AUTHENTICATED" in arm["reasons"] for arm in result["arms"].values()))
        self.assertIn("research_source_audit.py", pipeline.implementation_identity())

    def test_same_holdout_cannot_swap_source_policy_after_review(self):
        bundle = self.fixture.register()
        spec, evidence = pipeline.context(bundle)
        output = self.fixture.root / "runs"
        pipeline.run(bundle, "build-portfolio-validation", windows_fixture.payload(spec, evidence), output)
        self.fixture.documents["execution"]["portfolio_source_audit"]["components"]["market"]["provider_id"] = "ANOTHER_PROVIDER"
        self.fixture.save_document("execution")
        changed = self.fixture.register()
        changed_spec, changed_evidence = pipeline.context(changed)
        inputs = windows_fixture.payload(changed_spec, changed_evidence)
        inputs["attempt_number"] = 2
        with self.assertRaisesRegex(ValueError, "家族评价规则已冻结"):
            pipeline.run(changed, "build-portfolio-validation", inputs, output)


if __name__ == "__main__":
    unittest.main()
