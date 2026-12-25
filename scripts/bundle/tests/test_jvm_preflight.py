import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


class JvmPreflightTest(unittest.TestCase):
    def setUp(self):
        self.checkout = Path(__file__).resolve().parents[3]
        (self.checkout / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(dir=self.checkout / "target")
        self.root = Path(self.temporary.name) / "installed with spaces"
        self.kit = self.root / "kit"
        self.write("bin/histmersion-server-jvm", (self.checkout / "scripts/bundle/server-jvm.sh").read_text(), 0o755)
        self.write("libexec/kit-common.sh", (self.checkout / "scripts/bundle/kit-common.sh").read_text())
        for path, content in {
            "classpath": "b.jar\na.jar\n",
            "lib/a.jar": "a",
            "lib/b.jar": "b",
            "native-image.args": "-J-Xmx12g\n",
            "main-class": "com.histmersion.server.histmersionServer\n",
            "graalvm-version": "25.0.5.1\n",
            "modules": "g:a:1\n",
            "excludes": "",
            "kit.json": "{}\n",
            "tools/sloth.jar": "sloth",
            "tools/SlothVerify.java": "verifier",
            "tools/resolver/classpath": "resolver.jar\n",
            "tools/resolver/resolver.jar": "resolver",
        }.items():
            self.write("kit/" + path, content)
        self.seal()
        self.write("jdk/release", 'JAVA_VERSION="25.0.2"\n')
        self.write("jdk/bin/java", '#!/bin/bash\nprintf "%s\\n" "$@" > "$JVM_ARGS"\n', 0o755)
        self.environment = {
            key: value for key, value in os.environ.items()
            if not key.startswith("HISTMERSION_") and key not in ("JAVA_HOME", "GRAALVM_HOME")
        }
        self.environment.update(
            HOME=str(self.root / "home"), SDKMAN_DIR=str(self.root / "no-sdkman"),
            HISTMERSION_JAVA_HOME=str(self.root / "jdk"), HISTMERSION_DATA_DIR=str(self.root / "data"),
            JVM_ARGS=str(self.root / "arguments"),
        )

    def tearDown(self):
        self.temporary.cleanup()

    def write(self, name, content, mode=0o644):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
        path.chmod(mode)
        return path

    def seal(self):
        entries = []
        for path in sorted(self.kit.rglob("*")):
            if path.is_file() and path.name != "SHA256SUMS":
                entries.append(f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.relative_to(self.kit)}\n")
        (self.kit / "SHA256SUMS").write_text("".join(entries))

    def launch(self):
        return subprocess.run(
            ["/bin/bash", str(self.root / "bin/histmersion-server-jvm"), "--self-check"],
            cwd=self.root, env=self.environment, capture_output=True, text=True,
        )

    def refused(self):
        result = self.launch()
        self.assertEqual(result.returncode, 3, result.stdout + result.stderr)
        self.assertFalse((self.root / "arguments").exists())

    def test_order_main_options_and_arguments_survive_relocation(self):
        self.environment["HISTMERSION_JVM_OPTS"] = "-Xmx512m -Xss4m"
        result = self.launch()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual((self.root / "arguments").read_text().splitlines(), [
            "-Xmx512m", "-Xss4m", "-cp", f"{self.kit}/lib/b.jar:{self.kit}/lib/a.jar",
            "com.histmersion.server.histmersionServer", "--self-check",
        ])

    def test_empty_jvm_options_work_on_bash_32(self):
        result = self.launch()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual((self.root / "arguments").read_text().splitlines()[0], "-cp")

    def test_changed_jar_is_refused_before_java(self):
        self.write("kit/lib/a.jar", "changed")
        self.refused()

    def test_missing_jar_is_refused_before_java(self):
        (self.kit / "lib/a.jar").unlink()
        self.refused()

    def test_unlisted_file_is_refused_before_java(self):
        self.write("kit/lib/injected.jar", "extra")
        self.refused()

    def test_unlisted_resolver_is_refused_before_java(self):
        self.write("kit/tools/resolver/extra.jar", "extra")
        self.refused()

    def test_checksum_path_escape_is_refused_before_reading_it(self):
        sums = self.kit / "SHA256SUMS"
        sums.write_text(sums.read_text() + "0" * 64 + "  ../outside\n")
        self.refused()

    def test_classpath_escape_is_refused_even_when_checksummed(self):
        self.write("kit/classpath", "../outside.jar\n")
        self.seal()
        self.refused()

    def test_duplicate_classpath_is_refused_even_when_checksummed(self):
        self.write("kit/classpath", "a.jar\na.jar\n")
        self.seal()
        self.refused()

    def test_symlink_is_refused(self):
        path = self.kit / "lib/a.jar"
        path.unlink()
        path.symlink_to(self.kit / "lib/b.jar")
        self.seal()
        self.refused()

    def test_missing_metadata_is_refused_even_when_checksummed(self):
        (self.kit / "main-class").unlink()
        self.seal()
        self.refused()

    def test_checkout_native_argument_is_refused_even_when_checksummed(self):
        self.write("kit/native-image.args", "-cp\n/checkout/lib.jar\n")
        self.seal()
        self.refused()

    def test_wrong_jdk_major_is_refused(self):
        self.write("jdk/release", 'JAVA_VERSION="24.0.2"\n')
        self.refused()

    def test_changed_manifest_is_refused(self):
        self.write("kit/kit.json", json.dumps({"changed": True}))
        self.refused()

    def test_duplicate_checksum_entries_are_refused(self):
        sums = self.kit / "SHA256SUMS"
        sums.write_text(sums.read_text() + sums.read_text().splitlines(keepends=True)[0])
        self.refused()


if __name__ == "__main__":
    unittest.main()
