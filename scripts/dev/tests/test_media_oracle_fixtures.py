import contextlib
import io
import json
from pathlib import Path
import runpy
import shutil
import tempfile
import unittest


class MediaOracleFixtures(unittest.TestCase):
    def setUp(self):
        self.root = Path(__file__).resolve().parents[3]
        self.tool = runpy.run_path(str(self.root / "scripts/dev/media-oracle-fixtures.py"))
        (self.root / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(dir=self.root / "target")
        self.fixture = Path(self.temporary.name)
        scripts = self.fixture / "scripts/dev"
        scripts.mkdir(parents=True)
        shutil.copyfile(self.root / "scripts/dev/media-oracle-capture.py", scripts / "media-oracle-capture.py")
        self.directory = self.fixture / "modules/server/src/test/resources/oracle/media/http"
        self.directory.mkdir(parents=True)

    def tearDown(self):
        self.temporary.cleanup()

    def install(self):
        body = b"[]"
        digest = self.tool["sha256"](body)
        name = f"response-{digest}.bin"
        (self.directory / name).write_bytes(body)
        artifact = {"file": name, "sha256": digest, "bytes": len(body)}
        entry = {"checkpoint": artifact, "request": {"body": artifact}, "response": {"body": artifact}}
        manifest = (json.dumps(entry) + "\n").encode()
        (self.directory / "captures.jsonl").write_bytes(manifest)
        provenance = {
            "master": self.tool["MASTER"], "suite": self.tool["SUITE"], "counts": self.tool["COUNTS"],
            "artifacts": {
                name: {"sha256": digest, "bytes": len(body)},
                "captures.jsonl": {"sha256": self.tool["sha256"](manifest), "bytes": len(manifest)},
            },
        }
        (self.directory / "provenance.json").write_text(json.dumps(provenance))
        return name

    def verify(self):
        with contextlib.redirect_stdout(io.StringIO()):
            self.tool["verify"](self.fixture)

    def test_verify_every_artifact_before_accepting_the_manifest(self):
        name = self.install()
        self.verify()
        (self.directory / name).write_bytes(b"[1]")
        with self.assertRaisesRegex(ValueError, "artifact changed"):
            self.verify()

    def test_refuse_unlisted_files_in_the_fixture_directory(self):
        self.install()
        (self.directory / "extra.bin").write_bytes(b"extra")
        with self.assertRaisesRegex(ValueError, "unlisted files"):
            self.verify()

    def test_refuse_artifact_path_traversal(self):
        entry = {"checkpoint": {"file": "../elsewhere.sql"}, "request": {"body": {}}, "response": {"body": {}}}
        (self.directory / "captures.jsonl").write_text(json.dumps(entry) + "\n")
        with self.assertRaisesRegex(ValueError, "relative filename"):
            self.tool["artifacts"](self.directory)


if __name__ == "__main__":
    unittest.main()
