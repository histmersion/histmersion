import importlib.util
import tempfile
import unittest
from pathlib import Path


spec = importlib.util.spec_from_file_location("docs_numbering", Path(__file__).parents[1] / "numbering.py")
numbering = importlib.util.module_from_spec(spec)
spec.loader.exec_module(numbering)


class RecordNumberSuite(unittest.TestCase):
    def test_distinct_numbers_pass(self):
        self.assertEqual(numbering.record_clashes(["0001-a.md", "0002-b.md", "README.md"]), [])

    def test_a_shared_number_fails_naming_both_records(self):
        clashes = numbering.record_clashes(["0085-bound-memory.md", "0085-other.md"])
        self.assertEqual(len(clashes), 1)
        self.assertIn("0085 numbers 0085-bound-memory.md, 0085-other.md", clashes[0])

    def test_the_numbers_shared_before_the_check_stay_admitted(self):
        self.assertEqual(numbering.record_clashes(sorted(numbering.NUMBERS_SHARED_BEFORE_UNIQUENESS)), [])

    def test_a_third_record_on_an_admitted_number_fails(self):
        names = ["0018-research-state-from-stored-attempts.md", "0018-structured-log.md", "0018-another.md"]
        self.assertEqual(len(numbering.record_clashes(names)), 1)

    def test_files_that_are_not_records_are_ignored(self):
        self.assertEqual(numbering.record_clashes(["README.md", "template.md", "0001-a.md"]), [])

    def test_the_repository_records_are_unique(self):
        self.assertEqual(numbering.check_records(Path(__file__).resolve().parents[3]), [])

    def test_a_directory_with_a_clash_fails(self):
        with tempfile.TemporaryDirectory() as temporary:
            records = Path(temporary) / "docs" / "adr"
            records.mkdir(parents=True)
            for name in ("0090-one.md", "0090-two.md"):
                (records / name).write_text("# record\n", encoding="utf-8")
            self.assertEqual(len(numbering.check_records(Path(temporary))), 1)


if __name__ == "__main__":
    unittest.main()
