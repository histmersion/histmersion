from pathlib import Path
import runpy
import unittest
from unittest.mock import patch


class MediaRestoredServe(unittest.TestCase):
    def setUp(self):
        root = Path(__file__).resolve().parents[3]
        self.tool = runpy.run_path(str(root / "scripts/dev/media-restored-serve.py"))

    def test_reject_unsafe_names_before_starting_any_process(self):
        with patch("subprocess.check_output") as query, patch("subprocess.Popen") as launch:
            for name in ("histmersion", "postgres", "example_test'", "a" * 64 + "_test"):
                with self.assertRaises(ValueError):
                    self.tool["serve"]("next", name)
            query.assert_not_called()
            launch.assert_not_called()

    def test_refuse_an_unknown_side(self):
        with self.assertRaisesRegex(ValueError, "only master or next"):
            self.tool["serve"]("production", "example_test")

    def test_refuse_unbounded_repetitions_before_starting_any_process(self):
        with patch("subprocess.Popen") as launch:
            for runs in (0, 4, 100):
                with self.assertRaisesRegex(ValueError, "one to three"):
                    self.tool["serve"]("next", "example_test", runs)
            launch.assert_not_called()

    def test_master_is_one_original_process_per_capture(self):
        with patch("subprocess.check_output") as query, patch("subprocess.Popen") as launch:
            with self.assertRaisesRegex(ValueError, "one master"):
                self.tool["serve"]("master", "example_test", 2)
            query.assert_not_called()
            launch.assert_not_called()

    def test_refuse_a_different_master_before_installing_a_fixture(self):
        with patch("subprocess.check_output", return_value="different\n"), patch("subprocess.Popen") as launch:
            with self.assertRaisesRegex(ValueError, "pinned master"):
                self.tool["serve"]("master", "example_test")
            launch.assert_not_called()


if __name__ == "__main__":
    unittest.main()
