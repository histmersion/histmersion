import importlib.util
import json
from pathlib import Path
import tempfile
import unittest


SPEC = importlib.util.spec_from_file_location("m8", Path(__file__).parents[1] / "CopyM8Capture.py")
m8 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(m8)


class CopyM8CaptureTest(unittest.TestCase):
    def fixture(self, path):
        path.mkdir()
        (path / "fixture.sql").write_bytes(b"SQL fixture\n")
        provenance = dict(master=m8.PIN, port=55473, artifacts={"fixture.sql": m8.sha256(b"SQL fixture\n")})
        (path / "provenance.json").write_text(json.dumps(provenance))

    def test_only_a_complete_hash_verified_capture_can_be_copied(self):
        with tempfile.TemporaryDirectory() as temporary:
            source = Path(temporary) / "source"
            self.fixture(source)
            m8.verify(source)
            (source / "fixture.sql").write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError, "artifact changed"):
                m8.verify(source)

    def test_symlinked_artifacts_are_rejected(self):
        with tempfile.TemporaryDirectory() as temporary:
            source = Path(temporary) / "source"
            self.fixture(source)
            (source / "linked.sql").symlink_to(source / "fixture.sql")
            provenance = dict(master=m8.PIN, port=55473,
                              artifacts={"linked.sql": m8.sha256(b"SQL fixture\n")})
            (source / "provenance.json").write_text(json.dumps(provenance))
            with self.assertRaisesRegex(ValueError, "escapes"):
                m8.verify(source)

    def test_unmanifested_files_are_rejected(self):
        with tempfile.TemporaryDirectory() as temporary:
            source = Path(temporary) / "source"
            self.fixture(source)
            (source / "unexpected").write_bytes(b"extra")
            with self.assertRaisesRegex(ValueError, "unmanifested"):
                m8.verify(source)

    def test_evidence_does_not_credit_an_unexecuted_supporting_answer(self):
        with tempfile.TemporaryDirectory() as temporary:
            source = Path(temporary) / "source"
            self.fixture(source)
            capture = json.dumps(dict(suite="LibraryOracleSuite"))
            (source / "request.json").write_text(capture)
            (source / "captures.jsonl").write_text(json.dumps(dict(file="request.json", sha256="request-hash")) + "\n")
            projection = dict(suite="LibraryOracleSuite", name="exchange.txt", kind="answer", body=dict(sha256="answer-hash"))
            (source / "projections.jsonl").write_text(json.dumps(projection) + "\n")
            provenance = dict(master=m8.PIN, port=55473,
                              artifacts={path.name: m8.sha256(path.read_bytes()) for path in source.iterdir()
                                         if path.name != "provenance.json"},
                              comparisons={"com.histmersion.server.LibraryOracleSuite": dict(tests=1, sha256="report-hash")})
            (source / "provenance.json").write_text(json.dumps(provenance))
            manifest = dict(answers=[dict(answer="library/exchange.txt", sha256="answer-hash"),
                                     dict(answer="library/lint.txt", sha256="lint-hash")])
            evidence = json.loads(m8.evidence(source, manifest))
            self.assertEqual(evidence["library/exchange.txt"]["hashes"], ["answer-hash", "request-hash"])
            self.assertEqual(evidence["library/exchange.txt"]["fixture_scope"], "suite")
            self.assertEqual(evidence["library/lint.txt"]["hashes"], ["lint-hash"])
            self.assertIsNone(evidence["library/lint.txt"]["original_comparison"])


if __name__ == "__main__":
    unittest.main()
