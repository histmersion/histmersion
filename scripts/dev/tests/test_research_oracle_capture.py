import hashlib
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest


spec = importlib.util.spec_from_file_location("capture", Path(__file__).parents[1] / "research-oracle-capture.py")
capture = importlib.util.module_from_spec(spec)
spec.loader.exec_module(capture)


class ResearchCapture(unittest.TestCase):
    def test_dump_headers_and_restrictions_are_removed(self):
        sql = b"--\n-- PostgreSQL database dump\n  -- header\n\\restrict abc\nSELECT 1;\n\\unrestrict abc\n-- end"
        self.assertEqual(capture.clean_sql(sql), b"SELECT 1;\n")

    def test_inline_and_nested_block_comments_keep_tokens_apart(self):
        sql = b"SELECT/* outer /* nested */ end */1; -- tail\n/* header\nend */\n"
        self.assertEqual(capture.clean_sql(sql), b"SELECT 1;  \n")

    def test_multiline_values_and_escaped_quotes_keep_their_bytes(self):
        sql = (
            b"INSERT INTO t VALUES ('it''s data\n-- keep this\n/* keep this */\n\\restrict data', "
            b"E'escaped \\'-- and /* data */', 'backslash\\', 'last');\n"
        )
        self.assertEqual(capture.clean_sql(sql), sql)

    def test_quoted_identifiers_and_dollar_values_keep_their_bytes(self):
        sql = b'SELECT "a""--/*b", $$-- data /* */$$, $tag$-- data$tag$;\n'
        self.assertEqual(capture.clean_sql(sql), sql)

    def test_incomplete_dump_is_refused(self):
        for sql in (b"SELECT 'unfinished", b"/* unfinished", b"SELECT $tag$unfinished", b"SELECT E'escaped \\"):
            with self.subTest(sql=sql), self.assertRaises(ValueError):
                capture.clean_sql(sql)

    def fixture(self, directory):
        sql = b"SET session_replication_role = replica;\n-- dump\nINSERT INTO t VALUES ('-- data');\n"
        digest = hashlib.sha256(sql).hexdigest()
        name = f"checkpoint-{digest}.sql"
        (directory / name).write_bytes(sql)
        entry = dict(fixture=name, sha256=digest, database="art", method="GET", path="/api/articles", step="read", body="")
        (directory / "captures.jsonl").write_text(json.dumps(entry) + "\n" + json.dumps(entry) + "\n")
        provenance = dict(master="pinned", capture_tool="original-tool", captures=2, fixtures=1, suites=dict(ResearchOracleSuite=4))
        (directory / "capture-provenance.json").write_text(json.dumps(provenance))
        return name, entry

    def test_sanitization_rehashes_references_and_records_its_origin(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            old_name, original_entry = self.fixture(directory)
            original_manifest = (directory / "captures.jsonl").read_bytes()
            original_provenance = (directory / "capture-provenance.json").read_bytes()
            capture.sanitize(directory)
            entries = [json.loads(line) for line in (directory / "captures.jsonl").read_text().splitlines()]
            self.assertEqual(entries[0], entries[1])
            entry = entries[0]
            for key in original_entry.keys() - {"fixture", "sha256"}:
                self.assertEqual(entry[key], original_entry[key])
            data = (directory / entry["fixture"]).read_bytes()
            self.assertEqual(data, b"SET session_replication_role = replica;\nINSERT INTO t VALUES ('-- data');\n")
            self.assertEqual(entry["sha256"], hashlib.sha256(data).hexdigest())
            self.assertEqual(entry["fixture"], f"checkpoint-{entry['sha256']}.sql")
            self.assertFalse((directory / old_name).exists())
            provenance = json.loads((directory / "capture-provenance.json").read_text())
            self.assertEqual(provenance["sanitization"], dict(
                source_capture_tool="original-tool",
                source_manifest_sha256=hashlib.sha256(original_manifest).hexdigest(),
                source_provenance_sha256=hashlib.sha256(original_provenance).hexdigest(),
            ))
            self.assertEqual(provenance["suites"], dict(ResearchOracleSuite=4))
            self.assertEqual(provenance["capture_tool"], hashlib.sha256(Path(capture.__file__).read_bytes()).hexdigest())
            before = {path.name: path.read_bytes() for path in directory.iterdir()}
            capture.sanitize(directory)
            self.assertEqual(before, {path.name: path.read_bytes() for path in directory.iterdir()})

    def test_sanitization_refuses_a_bad_repeated_digest_before_writing(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            _, entry = self.fixture(directory)
            with (directory / "captures.jsonl").open("a") as output:
                output.write(json.dumps(entry | dict(sha256="wrong")) + "\n")
            before = {path.name: path.read_bytes() for path in directory.iterdir()}
            with self.assertRaises(ValueError):
                capture.sanitize(directory)
            self.assertEqual(before, {path.name: path.read_bytes() for path in directory.iterdir()})


if __name__ == "__main__":
    unittest.main()
