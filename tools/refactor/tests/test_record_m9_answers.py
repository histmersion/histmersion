import importlib.util
from pathlib import Path
import unittest


SPEC = importlib.util.spec_from_file_location("record_m9", Path(__file__).resolve().parents[1] / "RecordM9Answers.py")
M9 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(M9)


class RecordM9AnswersTest(unittest.TestCase):
    def fixture(self):
        copy = M9.CAPTURE.tool("CopyM9Oracles")
        ledger = copy.generated()[2]
        runs = {(row["suite"], row["test"]) for row in ledger if row["answer"].startswith("automation/runs/")}
        runs |= {(Path(source).stem, name) for source, _, _, name in copy.FRESH_TESTS}
        events = [dict(kind="transcript", suite=suite, test=name, value="current master\n")
                  for suite, name in sorted(runs)]
        for answer in sorted({row["answer"] for row in ledger if not row["answer"].startswith("automation/runs/")}):
            prefix, name = answer.split("/", 1)
            suite = {"automation": "AutomationOracleSuite", "registries": "RegistrySnapshotSuite", "contract": "ContractSnapshotSuite"}[prefix]
            events.append(dict(kind="answer", suite=suite, test=name, value="supporting answer\n"))
        return events, ledger

    def test_every_original_and_additional_block_is_required_before_any_write(self):
        events, ledger = self.fixture()
        result = M9.answers(events, ledger)
        self.assertEqual(len(result), 21)
        self.assertEqual(sum(data.count(b"=== ") for data in result.values()), 194)
        with self.assertRaisesRegex(ValueError, "missing current-master"):
            M9.answers(events[1:], ledger)
        with self.assertRaisesRegex(ValueError, "duplicate"):
            M9.answers(events + [events[0]], ledger)

    def test_a_run_token_is_rejected_instead_of_written_as_an_answer(self):
        events, ledger = self.fixture()
        events[0]["value"] = "HISTMERSION_RUN_TOKEN=" + "hmrt_" + "0123456789abcdef" * 4
        with self.assertRaisesRegex(ValueError, "unredacted"):
            M9.answers(events, ledger)

    def test_inventory_changes_only_exact_answer_rows_and_requires_full_coverage(self):
        data = b"=== current case\ncurrent master\n"
        row = "| `oracle/automation/runs/Fixture.txt` | 1,000 | `" + "0" * 64 + "` | 1 | notYet |\n"
        updated = M9.inventory("before\n" + row + "after\n", {"automation/runs/Fixture.txt": data})
        self.assertIn(M9.CAPTURE.sha256(data), updated)
        self.assertTrue(updated.startswith("before\n"))
        self.assertTrue(updated.endswith("after\n"))
        with self.assertRaisesRegex(ValueError, "cover every answer"):
            M9.inventory("no table", {"automation/runs/Fixture.txt": data})


if __name__ == "__main__":
    unittest.main()
