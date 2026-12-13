import importlib.util
from pathlib import Path
import unittest


SPEC = importlib.util.spec_from_file_location("m8", Path(__file__).parents[1] / "InstrumentM8Capture.py")
m8 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(m8)


class InstrumentM8CaptureTest(unittest.TestCase):
    def test_exact_sites_reject_drift_and_repeated_instrumentation(self):
        self.assertEqual(m8.replace_once("left site right", "site", "new"), "left new right")
        for source in ("missing", "site site"):
            with self.assertRaises(ValueError):
                m8.replace_once(source, "site", "new")

    def test_pinned_suites_keep_original_comparisons_and_update_guards(self):
        output, sources = m8.patch()
        self.assertIn("M8Capture.scala", output)
        self.assertEqual(len(sources), 6)
        for path, source in sources.items():
            with self.subTest(path=path):
                self.assertIn('sys.env.get("HISTMERSION_UPDATE_ORACLE").contains("1")', source)
                if not path.endswith("DataTreeOracleSuite.scala"):
                    self.assertIn("M8Capture.identities(", source)
                self.assertIn("M8Capture.finished(", source)
                self.assertNotIn("http.send(", source)
                self.assertIn("M8Capture.send(http,", source)
                with self.assertRaises(ValueError):
                    m8.instrument(path.split("/")[-1][:-6], source)


if __name__ == "__main__":
    unittest.main()
