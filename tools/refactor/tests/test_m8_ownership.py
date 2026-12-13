import importlib.util
from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[3]
SPEC = importlib.util.spec_from_file_location("ownership", ROOT / "tools/refactor/M8Ownership.py")
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class OwnershipTest(unittest.TestCase):
    def setUp(self):
        self.sources = {name: (ROOT / MODULE.ROOT / name).read_bytes() for name in MODULE.ANSWERS}

    def test_every_original_line_is_owned_once_without_execution_credit(self):
        rows = MODULE.rows(self.sources)
        expected = [f"{name}:{line}" for name in MODULE.ANSWERS
                    for line in range(1, len(self.sources[name].splitlines()) + 1)]
        self.assertEqual([row["id"] for row in rows], expected)
        self.assertEqual(len(expected), len(set(expected)))
        self.assertTrue(all(row["execution"] == "notYet" for row in rows))

    def test_aliases_and_secondary_records_keep_their_actual_owners(self):
        rows = {row["id"]: row for row in MODULE.rows(self.sources)}
        self.assertEqual(rows["alias-tables.txt:1"]["binding"], "sources,source_aliases")
        self.assertEqual(rows["alias-tables.txt:10"]["owner"], "automation")
        self.assertEqual(rows["alias-tables.txt:19"]["owner"], "research")
        self.assertEqual(rows["alias-tables.txt:21"]["owner"], "media")

    def test_job_storage_and_the_producer_are_accounted_separately(self):
        rows = {row["id"]: row for row in MODULE.rows(self.sources)}
        self.assertEqual(rows["job-kinds.txt:31"]["owner"], "util.jobs")
        self.assertEqual(rows["job-kinds.txt:31"]["binding"], "util.data")
        self.assertEqual(rows["job-kinds.txt:161"]["binding"], "util.jobs")

    def test_noncontributed_files_are_not_discarded_or_invented_as_stores(self):
        rows = [row for row in MODULE.rows(self.sources) if row["answer"] == "data-tree.txt"]
        self.assertEqual({row["owner"] for row in rows},
                         {"library", "catalogue", "util.settings", "util.log", "server"})
        self.assertTrue(all(row["ownership_check"] is None for row in rows))
        self.assertEqual(rows[-1]["binding"], "IngestOriginals")
        self.assertEqual(rows[-1]["owner"], "library")

    def test_an_unknown_path_or_registration_refuses_generation(self):
        self.sources["data-tree.txt"] += b"f hidden/unowned.bin 1\n"
        with self.assertRaisesRegex(ValueError, "unowned file"):
            MODULE.rows(self.sources)
        self.sources["data-tree.txt"] = b"f config/a.conf 1\n"
        self.sources["registries/data.txt"] += b"  unknown\thidden\n"
        with self.assertRaisesRegex(ValueError, "unknown registration"):
            MODULE.rows(self.sources)


if __name__ == "__main__":
    unittest.main()
