import importlib.util
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch


SPEC = importlib.util.spec_from_file_location("m8", Path(__file__).parents[1] / "m8-oracle-capture.py")
m8 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(m8)


class M8CaptureTest(unittest.TestCase):
    def test_full_checkpoints_cannot_be_written_into_committed_resources(self):
        with self.assertRaisesRegex(ValueError, "never in the repository"):
            m8.artifact(m8.ROOT / "modules/server/util/src/test/resources/oracle/m8/capture", b"SQL", "sql")
        m8.scratch_output(m8.ROOT / "target/m8-capture")

    def test_only_the_isolated_test_target_is_accepted(self):
        expected = "postgresql://127.0.0.1:55473/m8_fixture_test"
        self.assertEqual(m8.target("jdbc:" + expected), expected)
        for url in ("postgresql://127.0.0.1:5432/live", "postgresql://127.0.0.1:55573/m8_test",
                    "postgresql://localhost:55473/m8_test", "postgresql://127.0.0.1:55473/live",
                    expected + "?options=other", expected + "#other", expected.replace("127.0.0.1", "user@127.0.0.1")):
            with self.subTest(url=url), self.assertRaises(ValueError):
                m8.target(url)

    def test_update_mode_and_missing_tools_fail_before_connecting(self):
        with tempfile.TemporaryDirectory() as directory:
            with patch.dict(os.environ, {"HISTMERSION_UPDATE_ORACLE": "1"}):
                with self.assertRaisesRegex(ValueError, "updates disabled"):
                    m8.preflight("postgresql://127.0.0.1:55473/m8_test", Path(directory))
            with patch.dict(os.environ, {"HISTMERSION_UPDATE_ORACLE": "0"}):
                with self.assertRaisesRegex(ValueError, "missing PostgreSQL capture prerequisite"):
                    m8.preflight("postgresql://127.0.0.1:55473/m8_test", Path(directory))

    def test_artifacts_check_both_hash_and_size(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            record = m8.artifact(directory, b"binary\x00\xff", "bin")
            self.assertEqual(m8.verify_artifact(directory, record), b"binary\x00\xff")
            with self.assertRaises(ValueError):
                m8.verify_artifact(directory, dict(record, bytes=1))
            (directory / record["file"]).write_bytes(b"corrupt")
            with self.assertRaises(ValueError):
                m8.verify_artifact(directory, record)

    def test_artifact_paths_cannot_escape(self):
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaises(ValueError):
                m8.verify_artifact(Path(temporary), dict(file="../secret", sha256="secret", bytes=0))

    def test_file_trees_preserve_empty_directories_and_binary_bytes(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            output = directory / "out"
            root = directory / "root"
            output.mkdir()
            (root / "empty").mkdir(parents=True)
            (root / "figure").write_bytes(b"\x00\xff")
            entries = m8.files(output, root)
            self.assertEqual(entries[0], dict(path="empty", directory=True))
            self.assertEqual(m8.verify_artifact(output, entries[1]["artifact"]), b"\x00\xff")
            (root / "link").symlink_to(root / "figure")
            with self.assertRaisesRegex(ValueError, "symlink"):
                m8.files(output, root)

    def test_only_the_synthetic_fixture_root_can_be_bound(self):
        root = Path("/fixture-root")
        self.assertEqual(m8.bind_root(b"path=/fixture-root/config", root), b"path=M8_FIXTURE_ROOT/config")
        with self.assertRaisesRegex(ValueError, "machine path"):
            m8.bind_root(b"/Users/somebody/private", root)
        with self.assertRaises(UnicodeDecodeError):
            m8.bind_root(b"\xff/fixture-root", root)

    def test_skipped_or_absent_original_comparisons_fail(self):
        with tempfile.TemporaryDirectory() as temporary:
            tree = Path(temporary)
            with self.assertRaisesRegex(ValueError, "exactly one"):
                m8.reports(tree)
            reports = tree / "target/test-reports"
            reports.mkdir(parents=True)
            for suite in m8.SUITES:
                (reports / f"TEST-{suite}.xml").write_text('<testsuite tests="1" failures="0" errors="0" skipped="0"/>')
            self.assertEqual(len(m8.reports(tree)), len(m8.SUITES))
            (reports / f"TEST-{m8.SUITES[0]}.xml").write_text('<testsuite tests="1" skipped="1"/>')
            with self.assertRaisesRegex(ValueError, "did not all pass"):
                m8.reports(tree)


if __name__ == "__main__":
    unittest.main()
