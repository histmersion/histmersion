from pathlib import Path
import runpy
import unittest
from unittest.mock import patch


class MediaRestoredWrite(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[3]
        self.tool = runpy.run_path(str(root / "scripts/dev/media-restored-write.py"))

    def test_names_are_isolated_without_changing_payloads_or_private_source_keys(self):
        body = [{"name": "fig-a.png", "base64": "AQID", "citekey": "zqfig2001_tell"}, {"name": "fig-a-again.png"}]
        result = self.tool["renamed"](body, "source_fig-a.png")
        self.assertEqual(result[0], {"name": "m7-s2-oracle-fig-a.png", "base64": "AQID", "citekey": "source_fig-a.png"})
        self.assertEqual(result[1], {"name": "m7-s2-oracle-fig-a-again.png"})

    def test_sql_literals_cannot_escape_their_value(self):
        self.assertEqual(self.tool["literal"]("a'b"), "'a''b'")

    def test_unsafe_database_names_are_refused_before_any_query(self):
        with patch("subprocess.check_output") as query:
            with self.assertRaises(ValueError):
                self.tool["replay"]("unused", "histmersion", "copy_test", 60001, 60002)
            query.assert_not_called()

    def test_writes_require_two_distinct_copies(self):
        with self.assertRaisesRegex(ValueError, "independent copies"):
            self.tool["replay"]("unused", "same_test", "same_test", 60001, 60002)


if __name__ == "__main__":
    unittest.main()
