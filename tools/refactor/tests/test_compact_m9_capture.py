import importlib.util
import base64
from decimal import Decimal
import json
from pathlib import Path
import tempfile
import unittest


SPEC = importlib.util.spec_from_file_location("compact_m9", Path(__file__).resolve().parents[1] / "CompactM9Capture.py")
M9 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(M9)


class CompactM9CaptureTest(unittest.TestCase):
    def test_only_initial_rows_are_retained_and_deletions_keep_independent_digests(self):
        with tempfile.TemporaryDirectory(dir=M9.ROOT / "target") as temporary:
            source = Path(temporary)
            values = [
                ("database", "fixture_test"),
                ("before", {"goals": [{"slug": "initial-goal", "creator": {"kind": "fixture"}}]}),
                ("model-script", ["scripted response"]),
                ("operation-after", {"goals": [{"slug": "generated-final-row-must-not-be-input"}]}),
                ("after", {"goals": []}),
                ("before", {"goals": []}),
            ]
            for index, (kind, value) in enumerate(values):
                data = M9.encoded(value)
                sha256 = M9.digest(data)
                (source / (sha256 + ".json")).write_bytes(data)
                record = dict(index=index, kind=kind, suite="Fixture", test="causal sequence",
                              body=dict(sha256=sha256, bytes=len(data)))
                (source / f"event-{index:08d}.json").write_bytes(M9.encoded(record))
            (source / "report.json").write_bytes(M9.encoded(dict(complete=False)))
            (source / "inputs.json").write_bytes(M9.encoded(dict(master=M9.capture_tool().PIN)))
            result = M9.compact(source, M9.ROOT / "target/fixture-master")
            joined = b"".join(result.values())
            self.assertIn(b"initial-goal", joined)
            self.assertIn(b"scripted response", joined)
            self.assertNotIn(b"generated-final-row-must-not-be-input", joined)
            scenario = json.loads(result["scenario.json"])
            self.assertEqual(len(scenario["initial"]), 1)
            self.assertEqual(scenario["states"][-2]["tables"]["goals"]["rows"], 0)
            self.assertEqual(scenario["states"][-1]["tables"], {})
            self.assertEqual(scenario["states"][-1]["previous"], scenario["states"][-2]["index"])
            self.assertEqual(scenario["states"][-1]["summary_sha256"], scenario["states"][-2]["summary_sha256"])
            self.assertFalse(json.loads(result["provenance.json"])["complete"])
            retained = source / "retained"
            retained.mkdir()
            for name, data in result.items():
                (retained / name).write_bytes(data)
            _, evidence = M9.verified(retained)
            self.assertEqual(evidence["states"], 4)
            self.assertEqual(evidence["tables"], 1)
            (retained / "orphan.json").write_text("{}")
            with self.assertRaisesRegex(ValueError, "inventory"):
                M9.verified(retained)

    def test_root_binding_is_explicit_and_unbound_machine_paths_are_refused(self):
        self.assertEqual(M9.bind("/tmp/owned/schema.json", [("/tmp/owned", "FIXTURE")]), "FIXTURE/schema.json")
        with self.assertRaises(ValueError):
            M9.bind("/tmp/unregistered/schema.json", [("/tmp/owned", "FIXTURE")])

    def test_every_column_including_identity_and_creator_affects_the_digest(self):
        original = {"goals": [dict(uid="one", creator=dict(kind="manual"), body="full text")]}
        for changed in (
            {"goals": [dict(uid="two", creator=dict(kind="manual"), body="full text")]},
            {"goals": [dict(uid="one", creator=dict(kind="unattributed"), body="full text")]},
            {"goals": [dict(uid="one", creator=dict(kind="manual"), body="other text")]},
            {"goals": []},
        ):
            self.assertNotEqual(M9.summary(original), M9.summary(changed))

    def test_exact_costs_are_never_rounded_through_a_binary_float(self):
        amount = Decimal("0.12345678901234567890123456789")
        other = Decimal("0.12345678901234567890123456788")
        self.assertIn(str(amount).encode(), M9.encoded(dict(cost=amount)))
        self.assertNotEqual(M9.summary(dict(usage=[dict(cost=amount)])), M9.summary(dict(usage=[dict(cost=other)])))

    def test_text_file_binding_preserves_unicode_bytes_and_the_independent_raw_hash(self):
        raw = "𐍈 /tmp/owned/paper\r\n\n".encode()
        bound = M9.bind(dict(base64=base64.b64encode(raw).decode()), [("/tmp/owned", "FIXTURE")])
        self.assertEqual(bound["utf8"], "𐍈 FIXTURE/paper\r\n\n")
        self.assertEqual(bound["raw_sha256"], M9.digest(raw))
        self.assertEqual(bound["bound_sha256"], M9.digest(bound["utf8"].encode()))

    def test_reference_hash_and_traversal_are_checked_before_reading(self):
        calls = []
        with self.assertRaises(ValueError):
            M9.expand(dict(input="../outside.json"), lambda name: calls.append(name))
        self.assertEqual(calls, [])
        with self.assertRaisesRegex(ValueError, "hash"):
            M9.expand(dict(input="0" * 64 + ".json"), lambda _: b"corrupt")


if __name__ == "__main__":
    unittest.main()
