import importlib.util
import json
from pathlib import Path
import tempfile
import unittest


SPEC = importlib.util.spec_from_file_location("m8", Path(__file__).parents[1] / "CompactM8Capture.py")
m8 = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(m8)


class CompactM8CaptureTest(unittest.TestCase):
    def fixture(self, path):
        path.mkdir()

        def artifact(content, extension):
            reference = dict(file=f"{m8.sha256(content)}.{extension}", sha256=m8.sha256(content), bytes=len(content))
            (path / reference["file"]).write_bytes(content)
            return reference

        empty = artifact(b"", "bin")
        body = artifact(b'{"ok":true}', "bin")
        backup = artifact(b"large generated archive" * 1000, "bin")
        before = artifact(b"CREATE TABLE public.sources (name text);\nINSERT INTO public.sources (name) VALUES ('before');\n", "sql")
        after = artifact(b"INSERT INTO public.sources (name) VALUES ('after;\n-- stored text');\n", "sql")
        request = dict(suite="FixtureOracleSuite", database="example_test", method="POST", path="/api/write",
                       step="write", headers="{}", body=empty, checkpoint=dict(snapshot=before),
                       files=[dict(path="work-backups/generated.dump", artifact=backup)])
        first = artifact(m8.encoded(request), "json")
        final = artifact(m8.encoded(dict(request, method="FINAL", checkpoint=dict(snapshot=after))), "json")
        (path / "captures.jsonl").write_bytes(m8.encoded(first) + m8.encoded(final))
        (path / "responses.jsonl").write_bytes(m8.encoded(dict(request=first, body=body, status=200, headers="{}")))
        (path / "projections.jsonl").write_bytes(b"")
        provenance = dict(master=m8.PIN, port=55473,
                          artifacts={f.name: m8.sha256(f.read_bytes()) for f in path.iterdir()})
        (path / "provenance.json").write_bytes(m8.encoded(provenance))
        return backup

    def test_only_one_base_and_no_generated_archives_or_sql_survive(self):
        with tempfile.TemporaryDirectory() as temporary:
            source = Path(temporary) / "source"
            backup = self.fixture(source)
            output = m8.compact(source)
            self.assertFalse(any(name.endswith(".sql") for name in output))
            self.assertNotIn(backup["file"], output)
            self.assertEqual(len([name for name in output if name.endswith("-base.json")]), 1)
            base = json.loads(output["FixtureOracleSuite-base.json"])["example_test"]
            self.assertIn("before", base["rows"]["sources"][0])
            self.assertNotIn(b"after;", output["FixtureOracleSuite-final.json"])
            final = json.loads(output["FixtureOracleSuite-final.json"])["example_test"]["tables"]["sources"]
            self.assertEqual(final["rows"], 1)
            self.assertEqual(len(final["row_digest"]), 1)

    def test_publication_is_reproducible_and_refuses_extra_or_changed_files(self):
        with tempfile.TemporaryDirectory() as temporary:
            source = Path(temporary) / "source"
            destination = Path(temporary) / "output"
            self.fixture(source)
            m8.publish(source, destination, False)
            m8.publish(source, destination, True)
            (destination / "unexpected.sql").write_bytes(b"not an input")
            with self.assertRaisesRegex(ValueError, "extra or missing"):
                m8.publish(source, destination, True)

    def test_missing_response_fails_instead_of_losing_a_request(self):
        with tempfile.TemporaryDirectory() as temporary:
            source = Path(temporary) / "source"
            self.fixture(source)
            (source / "responses.jsonl").write_bytes(b"")
            with self.assertRaisesRegex(ValueError, "artifact changed"):
                m8.compact(source)

    def test_row_digest_includes_stored_text_bytea_and_duplicates_but_not_row_order(self):
        first = b"INSERT INTO public.t (body, bytes) VALUES ('a;\n-- data', '\\x00ff');"
        second = b"INSERT INTO public.t (body, bytes) VALUES ($$b; text$$, '\\xff00');"
        self.assertEqual(m8.summary(first + second), m8.summary(second + first))
        self.assertNotEqual(m8.summary(first + second), m8.summary(first + first + second))
        self.assertNotEqual(m8.summary(first), m8.summary(first.replace(b"00ff", b"ff00")))

    def test_incomplete_quoted_sql_is_rejected(self):
        for data in (b"INSERT INTO public.t (x) VALUES ('unfinished);", b"SELECT $$unfinished;", b"SELECT 1"):
            with self.assertRaises(ValueError):
                list(m8.statements(data))


if __name__ == "__main__":
    unittest.main()
