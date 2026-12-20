from pathlib import Path
import runpy
import unittest
from unittest.mock import patch


class MediaRestoredIiif(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[3]
        self.tool = runpy.run_path(str(root / "scripts/dev/media-restored-iiif.py"))

    def test_refuse_non_test_databases_ports_and_small_samples_before_io(self):
        with patch("subprocess.check_output") as query, patch("urllib.request.urlopen") as http:
            for name, port, samples in (("histmersion", 18080, 20), ("one_test", 55473, 20), ("one_test", 18080, 19)):
                with self.assertRaises(ValueError):
                    self.tool["measured"]("unused", name, port, samples, 20, 40)
            query.assert_not_called()
            http.assert_not_called()

    def test_refuse_figure_counts_outside_the_bounds_before_sql(self):
        with patch("subprocess.check_output") as query:
            for largest, spread in ((0, 40), (20, 1), (150, 51)):
                with self.assertRaises(ValueError):
                    self.tool["selected"]("unused", "one_test", largest, spread)
            query.assert_not_called()

    def test_p95_takes_the_nearest_rank_and_a_miss_by_a_fraction_fails(self):
        result = self.tool["summary"]([1.0] * 18 + [100.0001, 400.0])
        self.assertEqual(result["p50"], 1.0)
        self.assertEqual(result["p95"], 100.0001)
        self.assertEqual(result["max"], 400.0)
        self.assertFalse(result["p95_within_100ms"])
        self.assertTrue(self.tool["summary"]([100.0] * 20)["p95_within_100ms"])


if __name__ == "__main__":
    unittest.main()
