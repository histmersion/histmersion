import io
from pathlib import Path
import runpy
import tempfile
import unittest
from unittest.mock import Mock, patch


class MediaRestoredReset(unittest.TestCase):
    def setUp(self):
        self.root = Path(__file__).resolve().parents[3]
        self.tool = runpy.run_path(str(self.root / "scripts/dev/media-restored-reset.py"))

    def test_copy_keys_keep_postgres_text_escapes(self):
        self.assertEqual(self.tool["copy_token"]("a\tb\\c\nd"), b"a\\tb\\\\c\\nd")

    def test_only_the_matching_source_touch_is_read_and_the_child_is_stopped(self):
        process = Mock()
        process.stdout = io.BytesIO(b"COPY public.sources (citekey, full_text, updated_at) FROM stdin;\nother\ttext\\ncontinued\t2026-01-01 00:00:00+00\nsource2026\ttext\\tcontinued\t2026-01-02 03:04:05.123456+00\n\\.\n")
        process.poll.return_value = None
        with patch("subprocess.Popen", return_value=process):
            self.assertEqual(self.tool["original_touch"]("unused", "unused", "source2026"), "2026-01-02 03:04:05.123456+00")
        process.terminate.assert_called_once()
        process.wait.assert_called_once_with(timeout=30)

    def test_an_unidentified_archive_is_refused_before_any_database_access(self):
        with tempfile.TemporaryDirectory(dir=self.root / "target") as directory:
            archive = Path(directory) / "unidentified.dump"
            archive.write_bytes(b"not the identified archive")
            with patch("subprocess.check_output") as query:
                with self.assertRaisesRegex(ValueError, "exact identified"):
                    self.tool["reset"]("unused", archive)
                query.assert_not_called()


if __name__ == "__main__":
    unittest.main()
