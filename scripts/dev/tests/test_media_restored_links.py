from pathlib import Path
import runpy
import unittest


TOOLS = runpy.run_path(str(Path(__file__).resolve().parents[1] / "media-restored-links.py"))
READS = runpy.run_path(str(Path(__file__).resolve().parents[1] / "media-restored-read.py"))


class RestoredLinks(unittest.TestCase):
    def test_only_distinct_loopback_http_ports_are_admitted(self):
        valid = TOOLS["valid_ports"]
        self.assertTrue(valid(60001, 60002))
        for port in (0, 80, 5432, 55473, 55573, 65536):
            self.assertFalse(valid(port, 60001))
            self.assertFalse(valid(60001, port))
        self.assertFalse(valid(60001, 60001))

    def test_a_proposed_status_difference_never_counts_as_exact_acceptance(self):
        accepted = TOOLS["accepted"]
        self.assertTrue(accepted({"same": True, "stored_contract": True, "within_100ms": True}))
        for field in ("same", "stored_contract", "within_100ms"):
            report = {"same": True, "stored_contract": True, "within_100ms": True}
            report[field] = False
            self.assertFalse(accepted(report))

    def test_timestamp_comparison_preserves_updated_at_microseconds_and_array_order(self):
        canonical = READS["canonical"]
        self.assertEqual(canonical({"updatedAt": "2026-01-02T03:04:05.123456Z"}), {"updatedAt": "2026-01-02T03:04:05.123456+00:00"})
        self.assertNotEqual(canonical({"updatedAt": "2026-01-02T03:04:05.123456Z"}), canonical({"updatedAt": "2026-01-02T03:04:05.123457Z"}))
        self.assertEqual(canonical([2, 1]), [2, 1])


if __name__ == "__main__":
    unittest.main()
