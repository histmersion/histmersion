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
        self.write("jdk/bin/java", '#!/bin/bash\nprintf "%s\\n" "$@" --end-- >> "$JVM_ARGS"\n'
                   'env | grep "^HISTMERSION_" | sort > "$JVM_ARGS.env"\n', 0o755)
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

    def launch(self, launcher="bin/histmersion-server-jvm"):
        return subprocess.run(
            ["/bin/bash", str(self.root / launcher), "--self-check"],
            cwd=self.root, env=self.environment, capture_output=True, text=True,
        )

    def calls(self):
        lines = (self.root / "arguments").read_text().splitlines()
        result, current = [], []
        for line in lines:
            if line == "--end--":
                result.append(current)
                current = []
            else:
                current.append(line)
        return result

    def plugins(self, current=True):
        plugins = self.root / "data/plugins"
        self.write("data/plugins/hello.jar", "plugin")
        self.write("data/plugins/lib/dep.jar", "dependency")
        self.write("data/plugins/lib/classpath", "dep.jar\n")
        digest = hashlib.sha256(b"plugin").hexdigest()
        self.write("data/plugins/lib/inputs", f"{digest}  hello.jar\n" if current else "stale\n")
        return plugins

    def refused(self):
        result = self.launch()
        self.assertEqual(result.returncode, 3, result.stdout + result.stderr)
        self.assertFalse((self.root / "arguments").exists())

    def test_order_main_options_and_arguments_survive_relocation(self):
        self.environment["HISTMERSION_JVM_OPTS"] = "-Xmx512m -Xss4m"
        result = self.launch()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.calls(), [[
            "-Xmx512m", "-Xss4m", "-cp", f"{self.kit}/lib/b.jar:{self.kit}/lib/a.jar",
            "com.histmersion.server.histmersionServer", "--self-check",
        ]])

    def test_empty_jvm_options_work_on_bash_32(self):
        result = self.launch()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.calls()[0][0], "-cp")

    def test_install_and_runtime_are_exported_to_the_server(self):
        result = self.launch()
        self.assertEqual(result.returncode, 0, result.stderr)
        exported = (self.root / "arguments.env").read_text().splitlines()
        self.assertIn(f"HISTMERSION_HOME={self.root}", exported)
        self.assertIn("HISTMERSION_RUNTIME=true", exported)

    def test_a_jvm_release_starts_the_server_through_the_same_launcher(self):
        self.write("bin/histmersion-server", (self.checkout / "scripts/bundle/server-jvm.sh").read_text(), 0o755)
        result = self.launch("bin/histmersion-server")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.calls()[0][-2:], ["com.histmersion.server.histmersionServer", "--self-check"])

    def test_plugins_and_their_dependencies_follow_the_kit_in_order(self):
        plugins = self.plugins()
        result = self.launch()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.calls(), [[
            "-cp", f"{self.kit}/lib/b.jar:{self.kit}/lib/a.jar:{plugins}/hello.jar:{plugins}/lib/dep.jar",
            "com.histmersion.server.histmersionServer", "--self-check",
        ]])

    def test_stale_plugin_dependencies_are_resolved_before_the_server_starts(self):
        plugins = self.plugins(current=False)
        result = self.launch()
        self.assertEqual(result.returncode, 0, result.stderr)
        resolver, server = self.calls()
        self.assertIn("com.histmersion.pluginresolver.pluginResolver", resolver)
        self.assertEqual(resolver[-5:], ["--lib", f"{plugins}/lib", "--histmersion-repo", f"{self.root}/maven",
                                         f"{plugins}/hello.jar"])
        self.assertEqual(server[-2:], ["com.histmersion.server.histmersionServer", "--self-check"])

    def test_unsigned_plugins_are_refused_when_provenance_is_on(self):
        self.plugins()
        self.write("data/signing/gpg-key", "ABCDEF\n")
        self.write("bin/histmersion-signing", "#!/bin/bash\nexit 1\n", 0o755)
        self.refused()
        self.write("bin/histmersion-signing", "#!/bin/bash\n[ \"$1\" = verify-plugins ]\n", 0o755)
        result = self.launch()
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_a_missing_kit_is_refused(self):
        for path in sorted(self.kit.rglob("*"), reverse=True):
            path.unlink() if path.is_file() else path.rmdir()
        self.kit.rmdir()
        self.refused()

    def test_jvm_cli_keeps_its_order_and_refuses_without_its_jars(self):
        self.write("bin/histmersion", (self.checkout / "scripts/bundle/cli-jvm.sh").read_text(), 0o755)
        self.write("cli-jvm/lib/001-b.jar", "b")
        self.write("cli-jvm/lib/002-a.jar", "a")
        self.write("cli-jvm/classpath", "001-b.jar\n002-a.jar\n")
        self.write("cli-jvm/main-class", "com.histmersion.cli.histmersionCli\n")
        self.environment["HISTMERSION_CLI_JVM_OPTS"] = "-Xmx256m"
        result = self.launch("bin/histmersion")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.calls(), [[
            "-Xmx256m", "-cp", f"{self.root}/cli-jvm/lib/001-b.jar:{self.root}/cli-jvm/lib/002-a.jar",
            "com.histmersion.cli.histmersionCli", "--self-check",
        ]])
        (self.root / "cli-jvm/classpath").unlink()
        self.refused_by("bin/histmersion")

    def refused_by(self, launcher):
        (self.root / "arguments").unlink(missing_ok=True)
        result = self.launch(launcher)
        self.assertEqual(result.returncode, 3, result.stdout + result.stderr)
        self.assertFalse((self.root / "arguments").exists())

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
