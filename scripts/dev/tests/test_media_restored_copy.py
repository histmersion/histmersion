from pathlib import Path
import runpy
import tempfile
from types import SimpleNamespace
import unittest
from unittest.mock import patch


class MediaRestoredCopy(unittest.TestCase):
    def setUp(self):
        self.root = Path(__file__).resolve().parents[3]
        self.tool = runpy.run_path(str(self.root / "scripts/dev/media-restored-copy.py"))

    def test_refuse_production_names_and_sql_fragments(self):
        for name in ("histmersion", "postgres", "example", "Mixed_test", "example_test_extra", "a" * 64 + "_test", "a_test'; DROP DATABASE histmersion; --"):
            with self.assertRaises(ValueError):
                self.tool["checked_name"](name)
        self.assertEqual(self.tool["checked_name"]("histmersion_m7_s3_master_test"), "histmersion_m7_s3_master_test")

    def test_refuse_exhausted_or_disabled_disk_headroom(self):
        with patch("shutil.disk_usage", return_value=SimpleNamespace(free=100)):
            for reserve in (0, -1, 100, 101):
                with self.assertRaises(ValueError):
                    self.tool["available"](self.root, reserve)
            self.assertEqual(self.tool["available"](self.root, 99), 100)

    def test_cloning_refuses_production_sources_and_identical_names(self):
        with patch("subprocess.check_output") as query:
            for source, target in (("histmersion", "copy_test"), ("source_test", "histmersion"), ("same_test", "same_test")):
                with self.assertRaises(ValueError):
                    self.tool["cloned"](self.root, source, target, 10)
            query.assert_not_called()

    def test_existing_database_is_never_created_over_or_dropped(self):
        (self.root / "target").mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(dir=self.root / "target") as temporary:
            directory = Path(temporary)
            archive = directory / "fixture.dump"
            archive.write_bytes(b"PGDMP")
            with patch("subprocess.check_output", side_effect=[str(directory), "1"]), patch("subprocess.run") as run, patch("shutil.disk_usage", return_value=SimpleNamespace(free=100)):
                with self.assertRaisesRegex(ValueError, "already exists"):
                    self.tool["restore"](directory, archive, "histmersion_m7_s3_master_test", 10)
                run.assert_not_called()


if __name__ == "__main__":
    unittest.main()
