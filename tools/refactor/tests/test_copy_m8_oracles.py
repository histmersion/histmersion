import importlib.util
from pathlib import Path
import unittest


SPEC = importlib.util.spec_from_file_location("m8", Path(__file__).parents[1] / "CopyM8Oracles.py")
m8 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(m8)


class CopyM8OraclesTest(unittest.TestCase):
    def test_resolution_comments_remain_payload(self):
        data = ("# the resolution file and how it reads back\n"
                "# resolutions for bundle UUID from work — plan PLAN\n"
                "# left = this collection (here), right = the bundle.\n"
                "# Use with: histmersion merge plan\nanswer\n# applied\ndone\n").encode()
        entries = m8.ledger("data/merge.txt", data)
        self.assertEqual([entry["owner"] for entry in entries], ["S7", "S9"])
        self.assertEqual(entries[1]["line"], 6)
        self.assertEqual(entries[0]["sha256"], m8.sha256(data[:data.index(b"# applied")]))

    def test_nested_tables_keep_the_write_dependency(self):
        entries = m8.ledger("data/import.txt", b"# the rows\n## assets 2 rows\nbytes\n## sources 4 rows\n")
        self.assertEqual(len(entries), 3)
        self.assertTrue(all(entry["owner"] == "S8" and entry["status"] == "notYet" for entry in entries))
        self.assertEqual(entries[1]["kind"], "table")

    def test_archive_entries_are_separate_from_mutations(self):
        entries = m8.ledger("library/exchange.txt", b"# lib, crafted\n== put one\n200 {}\n"
                           b"# lib, whole\n== entities/sources.ndjson (1 lines)\n{}\n== blob 129 bytes\n")
        self.assertEqual([entry["owner"] for entry in entries], ["S5a", "S5a", "S4", "S4", "S4"])
        self.assertEqual(entries[4]["kind"], "archive")

    def test_all_plan_rounds_remain_distinct(self):
        entries = m8.ledger("catalogue/exchange.txt", b"# the plan, round 1\na\n# the plan, round 2\nb\n"
                           b"# the plan, round 3\nc\n# applied\nd\n# home's rows\n## events 1 rows\ne\n")
        self.assertEqual([entry["owner"] for entry in entries], ["S6", "S6", "S6", "S9", "S9", "S9"])
        self.assertEqual(len(set(entry["id"] for entry in entries)), len(entries))

    def test_planner_projections_and_empty_documents(self):
        entries = m8.ledger("merge/plans.txt", b"=== scenario\n-- plan\n{}\n-- final lines\n")
        self.assertEqual(len(entries), 3)
        self.assertTrue(all(entry["owner"] == "S6" for entry in entries))
        self.assertEqual(m8.ledger("data/storage.txt", b"{}\n")[0]["owner"], "S12")

    def test_registry_and_unknown_jobs_are_accounted_for(self):
        entries = m8.ledger("job-kinds.txt", b"ingest\tx\n  none\t-\nunknown\tx\n")
        self.assertEqual(len(entries), 3)
        self.assertTrue(all(entry["owner"] == "S1" for entry in entries))

    def test_existing_library_lint_is_not_duplicated(self):
        self.assertEqual(m8.resource_path("library/lint.txt"), m8.LIBRARY + "library/lint.txt")
        self.assertEqual(m8.source_path("merge/plans.txt"), "modules/core/src/test/resources/oracle/merge/plans.txt")


if __name__ == "__main__":
    unittest.main()
