import hashlib
import importlib.util
import os
from pathlib import Path
import sys
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[3]
SPEC = importlib.util.spec_from_file_location("plugin_template_check", ROOT / "scripts/bundle/plugin_template_check.py")
CHECK = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(CHECK)


class PluginTemplateChecks(unittest.TestCase):
    def setUp(self):
        (ROOT / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(prefix="plugin-template-unit-", dir=ROOT / "target")
        self.addCleanup(self.temporary.cleanup)
        self.repository = Path(self.temporary.name)
        (self.repository / "artifact.jar").write_bytes(b"plugin")
        self.manifest()

    def manifest(self):
        entries = []
        for path in sorted(self.repository.rglob("*")):
            if path.is_file() and path.name != "SHA256SUMS":
                entries.append(f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.relative_to(self.repository)}\n")
        (self.repository / "SHA256SUMS").write_text("".join(entries))

    def test_manifest_accepts_repeated_verification(self):
        CHECK.verified(self.repository)
        CHECK.verified(self.repository)

    def test_changed_artifact_is_refused(self):
        (self.repository / "artifact.jar").write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "checksum mismatch"):
            CHECK.verified(self.repository)

    def test_unlisted_artifact_is_refused(self):
        (self.repository / "unexpected.jar").write_bytes(b"unexpected")
        with self.assertRaisesRegex(ValueError, "cover every file"):
            CHECK.verified(self.repository)

    def test_missing_artifact_is_refused(self):
        (self.repository / "artifact.jar").unlink()
        with self.assertRaises(FileNotFoundError):
            CHECK.verified(self.repository)

    def test_symlink_is_refused_even_for_identical_bytes(self):
        (self.repository / "alias.jar").symlink_to(self.repository / "artifact.jar")
        self.manifest()
        with self.assertRaisesRegex(ValueError, "unsafe repository entry"):
            CHECK.verified(self.repository)

    def test_classpath_is_relative_and_relocatable(self):
        (self.repository / "tools").mkdir()
        (self.repository / "tools/api.txt").write_text("artifact.jar\n")
        self.assertEqual(CHECK.classpath(self.repository, "api"), str(self.repository / "artifact.jar"))

    def test_classpath_cannot_escape_repository(self):
        (self.repository / "tools").mkdir()
        (self.repository / "tools/api.txt").write_text(str(Path(sys.executable).resolve()) + "\n")
        with self.assertRaisesRegex(ValueError, "unsafe api classpath entry"):
            CHECK.classpath(self.repository, "api")

    def test_command_failure_and_warnings_are_failures(self):
        for program in ["import sys; sys.exit(1)", "print('[warn] compiler warning')"]:
            with self.assertRaises(RuntimeError):
                CHECK.execute([sys.executable, "-c", program], self.repository, dict(os.environ))

    def test_missing_transitive_maven_artifact_is_refused(self):
        directory = self.repository / "maven" / "com" / "histmersion" / "testkit" / "1"
        directory.mkdir(parents=True)
        (directory / "testkit-1.pom").write_text(
            '<project xmlns="http://maven.apache.org/POM/4.0.0"><dependencies><dependency>'
            '<groupId>com.histmersion</groupId><artifactId>host_3</artifactId><version>1</version>'
            '</dependency></dependencies></project>')
        with self.assertRaisesRegex(ValueError, "missing transitive Maven artifact: host_3:1"):
            CHECK.maven_closure(self.repository)


if __name__ == "__main__":
    unittest.main()
