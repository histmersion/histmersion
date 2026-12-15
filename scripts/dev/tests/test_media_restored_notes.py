from pathlib import Path
import runpy
import tempfile
import unittest
from unittest.mock import patch


class MediaRestoredNotes(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[3]
        self.tool = runpy.run_path(str(root / "scripts/dev/media-restored-notes.py"))

    def test_refuses_unsafe_database_names_before_queries_or_http(self):
        with patch("subprocess.check_output") as query, patch("urllib.request.urlopen") as http:
            with self.assertRaises(ValueError):
                self.tool["replay"]("unused", "histmersion", "copy_test", 60001, 60002)
            query.assert_not_called()
            http.assert_not_called()

    def test_requires_two_independent_copies_before_queries_or_http(self):
        with patch("subprocess.check_output") as query, patch("urllib.request.urlopen") as http:
            with self.assertRaisesRegex(ValueError, "independent test copies"):
                self.tool["replay"]("unused", "same_test", "same_test", 60001, 60002)
            query.assert_not_called()
            http.assert_not_called()

    def test_row_comparison_retains_field_presence_array_order_and_creator_differences(self):
        compare = self.tool["differences"]
        self.assertEqual(compare({"creator": {"kind": "unattributed"}}, {"creator": {"kind": "manual"}}), ["$.creator.kind"])
        self.assertEqual(compare({"rows": [1, 2]}, {"rows": [2, 1]}), ["$.rows[0]", "$.rows[1]"])
        self.assertEqual(compare({"rows": []}, {"rows": [1]}), ["$.rows"])
        self.assertEqual(compare({}, {"nullable": None}), ["$.nullable"])

    def test_refuses_database_ports_and_shared_http_ports_before_queries(self):
        for master, following in ((5432, 60002), (60001, 55473), (55573, 60002), (60001, 60001)):
            with patch("subprocess.check_output") as query:
                with self.assertRaisesRegex(ValueError, "distinct loopback HTTP ports"):
                    self.tool["replay"]("unused", "master_test", "next_test", master, following)
                query.assert_not_called()

    def test_cli_classpath_requires_existing_compiled_entries(self):
        with tempfile.TemporaryDirectory(prefix="hm-m7-classpath-") as directory:
            root = Path(directory)
            classes = root / "classes"
            classes.mkdir()
            log = root / "classpath.log"
            log.write_text(f"[info] * Attributed({classes})\n")
            self.assertEqual(self.tool["classpath"](log), str(classes))
            log.write_text(f"[info] * Attributed({root / 'absent.jar'})\n")
            with self.assertRaisesRegex(ValueError, "compiled fullClasspath"):
                self.tool["classpath"](log)
            jar = root / "fixture.jar"
            jar.touch()
            log.write_text("[info] * Attributed(${CSR_CACHE}/fixture.jar>sha256-0/1)\n")
            self.assertEqual(self.tool["classpath"](log, root), str(jar))


if __name__ == "__main__":
    unittest.main()
