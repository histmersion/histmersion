import importlib.util
from pathlib import Path
import unittest


SPEC = importlib.util.spec_from_file_location("copy_m9", Path(__file__).resolve().parents[1] / "CopyM9Oracles.py")
M9 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(M9)


class CopyM9OraclesTest(unittest.TestCase):
    def test_exact_blocks_preserve_nested_markdown_and_order(self):
        source = b"=== first\n## nested\nbody\n\n=== second\n"
        self.assertEqual(M9.transcript_blocks(source), [
            ("first", 1, b"=== first\n## nested\nbody\n\n"), ("second", 5, b"=== second\n")])

    def test_duplicate_and_missing_headings_are_refused(self):
        for source in (b"body\n", b"preamble\n=== one\n", b"=== one\n=== one\n"):
            with self.assertRaises(ValueError):
                M9.transcript_blocks(source)

    def test_full_manifest_is_pinned_and_uniquely_owned(self):
        contents, answers, ledger = M9.generated()
        self.assertEqual(len(answers), 21)
        runs = [row for row in ledger if row["answer"].startswith("automation/runs/")]
        self.assertEqual(len(runs), 194)
        self.assertEqual(len({(row["answer"], row["test"]) for row in ledger}), len(ledger))
        self.assertTrue(all(row["state"] == "notYet" and row["capture"] == "notRun" for row in ledger))
        for answer in answers:
            data = contents[M9.RESOURCES + "oracle/" + answer["resource"]]
            self.assertEqual(M9.sha256(data), answer["sha256"])

    def test_workflow_ownership_is_not_promoted_to_generic_registry(self):
        self.assertEqual(M9.supporting_owner("registries/engine.txt", "workflow\treview-article\tv6"), "S10")
        self.assertEqual(M9.supporting_owner("automation/workflows.txt", "workflow hint-effect\tv1"), "S11")
        self.assertEqual(M9.supporting_owner("registries/engine.txt", "manager kind\twatch"), "S11")

    def test_integration_requires_the_complete_transitive_prerequisites(self):
        self.assertEqual(M9.dependencies("S9"), [f"S{index}" for index in range(9)])
        self.assertEqual(M9.dependencies("S13"), [f"S{index}" for index in range(13)])

    def test_additional_cases_have_the_owner_selected_current_master_reference(self):
        contents, _, _ = M9.generated()
        import json
        fresh = json.loads(contents[M9.OUTPUT + "fresh-tests.json"])["tests"]
        self.assertEqual(len(fresh), 3)
        self.assertEqual({row["owner"] for row in fresh}, {"S9", "S12", "S13"})
        self.assertTrue(all(row["reference"] == "current master" and row["state"] == "notYet" for row in fresh))

    def test_encoding_refuses_run_tokens_before_the_write(self):
        token = "hmrt_" + "0123456789abcdef" * 4
        with self.assertRaisesRegex(ValueError, "unredacted"):
            M9.encoded(dict(answer="HISTMERSION_RUN_TOKEN=" + token))


if __name__ == "__main__":
    unittest.main()
