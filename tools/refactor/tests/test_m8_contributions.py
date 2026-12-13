import importlib.util
from pathlib import Path
import unittest


ROOT = Path(__file__).resolve().parents[3]
SPEC = importlib.util.spec_from_file_location("contributions", ROOT / "tools/refactor/M8Contributions.py")
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class ContributionsTest(unittest.TestCase):
    def setUp(self):
        self.owners, self.reports = MODULE.parse((ROOT / MODULE.SOURCE).read_text())

    def rendered(self, owner):
        rows = dict(self.owners)[owner]
        return MODULE.render(owner, rows, self.reports)

    def test_owner_order_and_all_entries_are_preserved(self):
        self.assertEqual([owner for owner, _ in self.owners], [
            "automation", "catalogue", "media", "library", "research", "personal", "util.data",
            "util.jobs", "util.identity", "util.log", "util.database",
        ])
        for owner, rows in self.owners:
            _, text = self.rendered(owner)
            self.assertIn(f'Contribution.Owner("{owner}")', text)
            for row in rows:
                if row[0] == "carried":
                    self.assertIn(f'Entry.Name("{row[1]}")', text)
                    for step in row[-1].removeprefix("steps=").split(","):
                        stage, rank = step.split("@")
                        self.assertIn(f"Entry.Step(Entry.Stage.{stage}, Entry.Rank({rank}))", text)

    def test_ownership_places_lower_adapters_at_composition(self):
        for owner in ("util.jobs", "util.identity", "util.log", "util.database"):
            path, text = self.rendered(owner)
            self.assertTrue(path.startswith("modules/server/"))
            self.assertIn("package server.data", text)
        self.assertTrue(self.rendered("library")[0].startswith("modules/library/model/"))

    def test_fix_policy_and_report_positions_are_explicit(self):
        text = "\n".join(self.rendered(owner)[1] for owner, _ in self.owners)
        self.assertEqual(text.count("Rule.Selection.EveryFix"), 2)
        self.assertEqual(text.count("Rule.Selection.WhenNamed"), 6)
        self.assertEqual(text.count("Rule.Order("), 34)
        self.assertIn('Rule.Name("dangling-article-links"), None, Rule.Order(14)', text)

    def test_log_rows_and_blob_capabilities_are_explicit(self):
        self.assertIn('Schema.Table("log_counts")', self.rendered("util.log")[1])
        self.assertIn("backup = Backup.Share(Vector.empty, Vector.empty", self.rendered("util.log")[1])
        self.assertIn("Entry.Blob.Body, Entry.Blob.Original", self.rendered("library")[1])
        self.assertIn("Entry.Blob.Asset", self.rendered("media")[1])
        self.assertIn("MergeRule.Projection.Prefix(MergeRule.Length(60))", self.rendered("automation")[1])

    def test_new_unknown_protocol_families_fail_generation(self):
        with self.assertRaisesRegex(ValueError, "unknown registry row"):
            MODULE.render("library", [["unknown", "hidden"]], self.reports)


if __name__ == "__main__":
    unittest.main()
