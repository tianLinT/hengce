import json
import sys
import tempfile
import unittest
from datetime import date
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import export_research_inventory as inventory


class Cursor:
    def __init__(self, connection):
        self.connection = connection

    def __enter__(self):
        return self

    def __exit__(self, *_):
        return False

    def execute(self, sql, params):
        self.connection.statements.append((sql, params))

    def fetchall(self):
        return self.connection.results.pop(0)


class Connection:
    def __init__(self, duplicate=False):
        self.statements = []
        quotes = [{"security_id": 1, "trade_date": date(2025, 1, 2)}]
        if duplicate:
            quotes += quotes
        self.results = [
            [{"version_id": 12, "trend_weight": 20}],
            [{"config_id": 1, "trend_weight": 20}],
            [{"security_id": 1, "symbol": "TEST", "listed_date": date(2000, 1, 1),
              "listed_flag": 0, "deleted_flag": 1}],
            [{"security_id": 1, "status_source": "TEST"}],
            [{"trade_date": date(2025, 1, 2), "trading_day_flag": 1, "source": "TEST"}],
            quotes,
        ]

    def cursor(self):
        return Cursor(self)


class ResearchInventoryTest(unittest.TestCase):
    def test_mysql_bit_flags_are_serialized_without_changing_their_meaning(self):
        self.assertEqual(1, inventory.json_value(b"\x01"))
        self.assertEqual(0, inventory.json_value(b"\x00"))
        with self.assertRaises(ValueError):
            inventory.json_value(b"unsupported binary")

    def test_keeps_historical_delisted_master_without_reading_outcomes(self):
        connection = Connection()
        result = inventory.collect(connection, date(2025, 1, 1), date(2025, 2, 1), 10)
        self.assertEqual("12", result["baseline.json"]["version"])
        self.assertEqual(0, result["universe-draft.json"]["securities"][0]["listed_flag"])
        self.assertEqual("DRAFT_NOT_REGISTERED", result["audit.json"]["status"])
        self.assertFalse(result["universe-draft.json"]["delisting_dates_reviewed"])
        for sql, params in connection.statements:
            self.assertTrue(sql.lstrip().startswith("SELECT"))
            self.assertNotIn("close_price", sql)
            self.assertNotIn("return_pct", sql)
        master_sql = connection.statements[2][0]
        self.assertNotIn("listed_flag=1", master_sql)
        self.assertNotIn("deleted_flag=0", master_sql)

    def test_factor_comparison_detects_missing_and_changed_parameters(self):
        version = {key: 2 for key in inventory.FACTOR_FIELDS}
        config = dict(version, atr_stop_multiplier="2.00")
        self.assertEqual("MATCH", inventory.compare_factor_config(version, config)["status"])
        config["trend_weight"] = 3
        result = inventory.compare_factor_config(version, config)
        self.assertEqual("MISMATCH", result["status"])
        self.assertEqual(["trend_weight"], result["different_fields"])
        config.pop("risk_weight")
        self.assertEqual("INCOMPLETE", inventory.compare_factor_config(version, config)["status"])

    def test_refuses_unbounded_queries_before_database_access(self):
        for limit in (0, 21):
            connection = Connection()
            with self.assertRaises(ValueError):
                inventory.collect(connection, date(2025, 1, 1), date(2025, 2, 1), limit)
            self.assertFalse(connection.statements)

    def test_duplicate_dates_fail_instead_of_becoming_extra_samples(self):
        with self.assertRaisesRegex(ValueError, "重复日K"):
            inventory.collect(Connection(True), date(2025, 1, 1), date(2025, 2, 1), 10)

    def test_files_have_matching_checksums_and_existing_output_is_preserved(self):
        documents = inventory.collect(Connection(), date(2025, 1, 1), date(2025, 2, 1), 10)
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / "export"
            inventory.write_inventory(documents, target)
            manifest = json.loads((target / "manifest.json").read_text(encoding="utf-8"))
            for name, digest in manifest["files"].items():
                self.assertEqual(digest, inventory.checksum((target / name).read_bytes()))
            before = (target / "manifest.json").read_bytes()
            with self.assertRaises(FileExistsError):
                inventory.write_inventory(documents, target)
            self.assertEqual(before, (target / "manifest.json").read_bytes())


if __name__ == "__main__":
    unittest.main()
