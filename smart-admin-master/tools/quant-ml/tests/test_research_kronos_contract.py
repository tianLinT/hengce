import copy
import sys
import unittest
from datetime import date, timedelta
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import research_kronos_contract as contract


def fixture():
    sessions = []
    current = date(2024, 1, 1)
    while len(sessions) < 80:
        if current.weekday() < 5:
            sessions.append(current.isoformat())
        current += timedelta(days=1)
    def bar(value, price=10):
        return {"date": value, "open": price, "high": price + 1, "low": price - 1,
                "close": price, "volume": 100, "amount": 1000}
    request = {"schema_version": "hengce.quant.kronos-request.v1", "research_only": True,
               "security_id": 1, "model_name": "NeoQuasar/Kronos-small", "revision": "a" * 40,
               "weights_sha256": "b" * 64, "tokenizer_sha256": "c" * 64,
               "volume_unit": "SHARES", "amount_unit": "CNY", "adjust_type": "forward",
               "point_in_time_input_audited": True, "pretraining_overlap_status": "AUDITED_NO_OVERLAP",
               "sample_count": 2, "seed": 19, "temperature": 1, "top_p": 0.9,
               "data_cutoff": sessions[59], "bars": [bar(value) for value in sessions[:60]],
               "calendar_sessions": sessions, "prediction_dates": sessions[60:]}
    response = {"research_only": True, "request_sha256": contract.validate_request(request)["request_sha256"],
                "paths": [[bar(value, price) for value in sessions[60:]] for price in (9, 11)]}
    return request, response


class ResearchKronosContractTest(unittest.TestCase):
    def test_preserves_path_dispersion_without_claiming_real_win_probability(self):
        request, response = fixture()
        result = contract.validate_response(request, response)
        self.assertAlmostEqual(0.5, result["summaries"]["20"]["sample_up_fraction"])
        self.assertLess(result["summaries"]["20"]["model_return_p05_pct"], 0)
        self.assertGreater(result["summaries"]["20"]["model_return_p95_pct"], 0)
        self.assertFalse(result["buy_allowed"])
        self.assertFalse(contract.validate_request(request)["execution_ready"])

    def test_missing_units_audit_identity_and_overlap_are_rejected(self):
        for key, value in (("amount_unit", "UNKNOWN"), ("volume_unit", "LOTS"),
                           ("weights_sha256", ""), ("point_in_time_input_audited", False),
                           ("pretraining_overlap_status", "UNKNOWN")):
            request, _ = fixture()
            request[key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                contract.validate_request(request)

    def test_bad_ohlc_duplicate_and_wrong_calendar_fail(self):
        request, _ = fixture()
        request["bars"][0]["high"] = 1
        with self.assertRaises(ValueError):
            contract.validate_request(request)
        request, _ = fixture()
        request["bars"][0] = dict(request["bars"][1])
        with self.assertRaises(ValueError):
            contract.validate_request(request)
        request, _ = fixture()
        request["prediction_dates"][0] = request["data_cutoff"]
        with self.assertRaises(ValueError):
            contract.validate_request(request)

    def test_averaged_or_mismatched_response_is_rejected(self):
        request, response = fixture()
        response["paths"] = response["paths"][:1]
        with self.assertRaisesRegex(ValueError, "原始采样"):
            contract.validate_response(request, response)
        request, response = fixture()
        request["seed"] += 1
        with self.assertRaisesRegex(ValueError, "同一输入"):
            contract.validate_response(request, response)


if __name__ == "__main__":
    unittest.main()
