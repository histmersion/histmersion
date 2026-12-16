import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch


SPEC = importlib.util.spec_from_file_location("m9_capture", Path(__file__).resolve().parents[1] / "m9-oracle-capture.py")
M9 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(M9)
INSTRUMENT = M9.tool("InstrumentM9Capture")


class M9OracleCaptureTest(unittest.TestCase):
    def test_only_the_guarded_test_cluster_is_accepted(self):
        self.assertEqual(M9.target("jdbc:postgresql://127.0.0.1:55473/automation_test"), "automation_test")
        for url in (
            "jdbc:postgresql://127.0.0.1:5432/automation_test",
            "jdbc:postgresql://127.0.0.1:55573/automation_test",
            "jdbc:postgresql://localhost:55473/automation_test",
            "jdbc:postgresql://127.0.0.1:55473/histmersion",
            "jdbc:postgresql://127.0.0.1:55473/automation_test?options=x",
            "jdbc:postgresql://user:pass@127.0.0.1:55473/automation_test",
            "jdbc:postgresql://127.0.0.1:55473/a/b_test",
        ):
            with self.assertRaises(ValueError):
                M9.target(url)

    def test_scratch_is_confined_before_any_mutation(self):
        with self.assertRaises(ValueError):
            M9.scratch(M9.ROOT / "modules")
        self.assertEqual(M9.scratch(M9.ROOT / "target/m9-test"), M9.ROOT / "target/m9-test")

    def test_instrumentation_requires_exactly_one_source_site(self):
        self.assertEqual(INSTRUMENT.transform("before", [("before", "after")]), "after")
        for source in ("absent", "before before"):
            with self.assertRaises(ValueError):
                INSTRUMENT.transform(source, [("before", "after")])
        self.assertTrue(all("/src/test/" in name for name in INSTRUMENT.EDITS))
        self.assertTrue(all("HISTMERSION_UPDATE" not in after for edits in INSTRUMENT.EDITS.values() for _, after in edits))

    def test_comparisons_are_independent_and_do_not_raise_on_a_mismatch(self):
        results = [M9.compare(expected, actual) for expected, actual in (("old", "new"), ("same", "same"), (None, "fresh"))]
        self.assertEqual([row["passing"] for row in results], [False, True, False])
        self.assertIsNone(results[-1]["expected_sha256"])
        source = M9.subprocess.check_output(["git", "show", f"{M9.PIN}:{INSTRUMENT.TEST}server/agents/RunTranscripts.scala"], text=True)
        changed = INSTRUMENT.transform(source, INSTRUMENT.EDITS[INSTRUMENT.TEST + "server/agents/RunTranscripts.scala"])
        teardown = changed.split("override def afterEach", 1)[1].split("override def munitFixtures", 1)[0]
        self.assertNotIn("fail(", teardown)
        self.assertNotIn("write(recorded)", teardown)

    def test_file_fingerprints_are_records_rather_than_secret_named_keys(self):
        self.assertEqual(M9.index({"ApiKey.scala": "digest"}), [dict(path="ApiKey.scala", sha256="digest")])

    def test_instrumentation_repeats_deletions_and_refuses_unrelated_changes(self):
        name = INSTRUMENT.TEST + "server/agents/Fixture.scala"
        with tempfile.TemporaryDirectory(dir=M9.ROOT / "target") as temporary:
            tree = Path(temporary)
            path = tree / name
            path.parent.mkdir(parents=True)
            path.write_text("before delete")
            def original(command, **kwargs):
                return INSTRUMENT.PIN if command[-1] == "HEAD" else "before delete"
            with patch.object(INSTRUMENT, "EDITS", {name: [(" delete", "")]}), patch.object(INSTRUMENT.subprocess, "check_output", original):
                INSTRUMENT.run(tree, False)
                INSTRUMENT.run(tree, False)
                INSTRUMENT.run(tree, True)
                self.assertEqual(path.read_text(), "before")
                path.write_text("unrelated")
                with self.assertRaisesRegex(ValueError, "other fixture"):
                    INSTRUMENT.run(tree, False)

    def test_capture_artifact_corruption_is_refused(self):
        with tempfile.TemporaryDirectory(dir=M9.ROOT / "target") as name:
            directory = Path(name)
            data = b'"model request"'
            digest = M9.sha256(data)
            body = directory / (digest + ".json")
            body.write_bytes(data)
            (directory / "event-00000000.json").write_text(json.dumps(dict(body=dict(sha256=digest, bytes=len(data)))))
            self.assertEqual(list(M9.events(directory))[0]["value"], "model request")
            body.write_bytes(b"corrupt")
            with self.assertRaises(ValueError):
                list(M9.events(directory))

    def test_update_flags_are_rejected_before_tools_or_connection(self):
        for key in ("HISTMERSION_UPDATE_ORACLE", "HISTMERSION_UPDATE_CONTRACT", "HISTMERSION_UPDATE_TRAFFIC"):
            with patch.dict(M9.os.environ, {key: "1"}):
                with self.assertRaisesRegex(ValueError, "original comparisons"):
                    M9.preflight("jdbc:postgresql://127.0.0.1:55473/m9_test", Path("missing"), Path("missing"))


if __name__ == "__main__":
    unittest.main()
