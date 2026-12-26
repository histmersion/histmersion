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

    def test_no_shared_number_is_admitted(self):
        names = ["0018-research-state-from-stored-attempts.md", "0018-structured-log.md"]
        self.assertEqual(len(numbering.record_clashes(names)), 1)

    def test_three_records_on_one_number_fail_once_naming_all(self):
        clashes = numbering.record_clashes(["0018-a.md", "0018-b.md", "0018-c.md", "0019-d.md"])
        self.assertEqual(len(clashes), 1)
        self.assertIn("0018 numbers 0018-a.md, 0018-b.md, 0018-c.md", clashes[0])

    def test_each_shared_number_is_reported(self):
        clashes = numbering.record_clashes(["0066-a.md", "0066-b.md", "0067-c.md", "0067-d.md", "0068-e.md"])
        self.assertEqual([clash.split()[1] for clash in clashes], ["0066", "0067"])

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
