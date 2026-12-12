import copy
import sys
import tempfile
import unittest
from datetime import date, timedelta
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import prepare_research_observations as observations
from export_research_inventory import write_inventory


class ResearchObservationsTest(unittest.TestCase):
    def setUp(self):
        sessions = []
        current = date(2024, 1, 1)
        while len(sessions) < 300:
            if current.weekday() < 5:
                sessions.append(current.isoformat())
            current += timedelta(days=1)
        self.sessions = sessions
        history = {"security_id": 1, "effective_start_date": "2000-01-01", "effective_end_date": None,
                   "listed_flag": 1, "st_flag": 0, "reliable_flag": 1, "status_source": "TEST"}
        self.documents = {
            "baseline.json": {"version": "TEST"},
            "factor-config.json": {"version_comparison": {"status": "MISMATCH"}},
            "universe-draft.json": {"securities": [{"security_id": 1, "listed_date": "2000-01-01"}],
                                    "status_history": [history]},
            "calendar.json": {"sessions": sessions},
            "quote-date-index.json": {"data_cutoff": sessions[-1],
                                      "rows": [{"security_id": 1, "trade_date": value} for value in sessions]},
        }

    def test_deterministic_shared_grid_and_label_purge_without_claiming_unseen_holdout(self):
        first = observations.prepare(self.documents, "fixture", stride=21)
        self.assertEqual(first, observations.prepare(self.documents, "fixture", stride=21))
        partitions = first["partitions-draft.json"]
        self.assertFalse(partitions["final_holdout_unseen"])
        rows = first["observations-draft.json"]["rows"]
        self.assertTrue(rows)
        for row in rows:
            self.assertEqual(0, self.sessions.index(row["observation_date"]) % 21)
            self.assertEqual(row["bar_dates"][20], row["label_dates"]["20"])
            self.assertLessEqual(row["label_dates"]["20"], partitions["partitions"][row["partition"]]["label_end"])
        audit = first["observation-audit.json"]
        self.assertEqual("MISMATCH", audit["baseline_config_comparison"]["status"])
        self.assertEqual(audit["counts"]["planned"], sum(value for key, value in audit["counts"].items() if key != "planned"))

    def test_observation_date_st_excluded_but_future_st_not_used_to_select_winners(self):
        history = self.documents["universe-draft.json"]["status_history"][0]
        history["effective_end_date"] = self.sessions[100]
        future = dict(history, effective_start_date=self.sessions[101], effective_end_date=None, st_flag=1)
        self.documents["universe-draft.json"]["status_history"].append(future)
        result = observations.prepare(self.documents, "fixture", stride=1)
        rows = result["observations-draft.json"]["rows"]
        crossing = [row for row in rows if row["observation_date"] <= self.sessions[100] < row["label_dates"]["20"]]
        self.assertTrue(crossing)  # Future ST does not erase earlier observations.
        self.assertGreater(result["observation-audit.json"]["counts"]["ST"], 0)

    def test_status_missing_unreliable_and_conflicting_are_distinct(self):
        original = self.documents["universe-draft.json"]["status_history"][0]
        at = date(2024, 1, 1)
        self.assertEqual("MISSING_STATUS", observations.status_at([], at))
        self.assertEqual("UNRELIABLE_STATUS", observations.status_at([dict(original, reliable_flag=0)], at))
        self.assertEqual("CONFLICTING_STATUS", observations.status_at([original, dict(original, listed_flag=0)], at))
        self.assertEqual("NOT_LISTED", observations.status_at([dict(original, listed_flag=0)], at))

    def test_duplicate_bar_and_unknown_security_fail(self):
        original = copy.deepcopy(self.documents)
        self.documents["quote-date-index.json"]["rows"].append(dict(self.documents["quote-date-index.json"]["rows"][0]))
        with self.assertRaisesRegex(ValueError, "重复"):
            observations.prepare(self.documents, "fixture")
        original["quote-date-index.json"]["rows"][0]["security_id"] = 99
        with self.assertRaisesRegex(ValueError, "标的池"):
            observations.prepare(original, "fixture")

    def test_source_manifest_tamper_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / "inventory"
            write_inventory(self.documents, target)
            documents, digest = observations.load_inventory(target)
            self.assertEqual(self.documents, documents)
            self.assertEqual(64, len(digest))
            (target / "calendar.json").write_text("{}", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "checksum"):
                observations.load_inventory(target)


if __name__ == "__main__":
    unittest.main()
