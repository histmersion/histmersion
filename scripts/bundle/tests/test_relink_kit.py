import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import selectors
import shutil
import stat
import subprocess
import tempfile
import time
import unittest
import urllib.request
import zipfile


class RelinkKitTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.checkout = Path(__file__).resolve().parents[3]
        cls.kit = cls.checkout / "target/kit"
        if not (cls.kit / "kit.json").is_file():
            raise AssertionError("assemble the real kit first: sbt --client server/relinkKit (SLOTH_JAR required)")
        cls.manifest = json.loads((cls.kit / "kit.json").read_text())

    def test_complete_inventory_and_every_checksum(self):
        files = {path.relative_to(self.kit).as_posix() for path in self.kit.rglob("*") if path.is_file()}
        self.assertEqual(files, set(self.manifest["files"]) | {"kit.json", "SHA256SUMS"})
        checksums = {}
        for line in (self.kit / "SHA256SUMS").read_text().splitlines():
            digest, name = line.split("  ", 1)
            self.assertNotIn(name, checksums)
            self.assertRegex(digest, r"^[0-9a-f]{64}$")
            checksums[name] = digest
            self.assertEqual(hashlib.sha256((self.kit / name).read_bytes()).hexdigest(), digest, name)
        self.assertEqual(set(checksums), files - {"SHA256SUMS"})

    def test_ordered_classpath_and_resolver_are_closed(self):
        names = (self.kit / "classpath").read_text().splitlines()
        self.assertEqual(names, self.manifest["classpath"])
        self.assertEqual(len(names), len(set(names)))
        self.assertEqual(set(names), {path.name for path in (self.kit / "lib").iterdir()})
        resolver = (self.kit / "tools/resolver/classpath").read_text().splitlines()
        self.assertEqual(resolver, self.manifest["resolverClasspath"])
        self.assertTrue(any("interface-" in name for name in resolver))
        entries = set()
        for name in resolver:
            with zipfile.ZipFile(self.kit / "tools/resolver" / name) as archive:
                entries.update(archive.namelist())
        self.assertIn("com/histmersion/pluginresolver/pluginResolver.class", entries)
        self.assertIn("coursierapi/Fetch.class", entries)

    def test_shipped_resolver_runs_with_only_its_declared_classpath(self):
        directory = self.kit / "tools/resolver"
        classpath = os.pathsep.join(str(directory / name) for name in self.manifest["resolverClasspath"])
        with tempfile.TemporaryDirectory(dir=self.checkout / "target") as temporary:
            library = Path(temporary) / "library"
            result = subprocess.run(
                [str(Path(os.environ["JAVA_HOME"]) / "bin/java"), "-cp", classpath,
                 "com.histmersion.pluginresolver.pluginResolver", "resolve",
                 "--kit", str(self.kit), "--lib", str(library)],
                cwd=temporary, text=True, capture_output=True, timeout=30,
            )
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            self.assertIn("resolved 0 plugin dependencies", result.stdout)
            for name in ("classpath", "inputs", "repositories"):
                self.assertEqual((library / name).read_bytes(), b"")

    def test_native_image_args_keep_full_settings_without_ci_proof_options(self):
        arguments = (self.kit / "native-image.args").read_text().splitlines()
        self.assertIn("--no-fallback", arguments)
        self.assertTrue(any(a.startswith("-J-Xmx") for a in arguments), arguments)
        for proof_only in ("--parallelism", "-Ob", "-J-XX:+UseParallelGC"):
            self.assertFalse(any(a.startswith(proof_only) for a in arguments), arguments)

    def test_metadata_agrees_and_has_no_checkout_or_absolute_paths(self):
        self.assertEqual((self.kit / "graalvm-version").read_text().strip(), self.manifest["graalvmVersion"])
        self.assertEqual((self.kit / "main-class").read_text().strip(), self.manifest["mainClass"])
        self.assertEqual((self.kit / "native-image.args").read_text().splitlines(), self.manifest["nativeImageArgs"])
        pins = (self.checkout / "scripts/bundle/graalvm-pins.txt").read_text().splitlines()
        self.assertEqual({line.split()[0] for line in pins if line and not line.startswith("#")}, {self.manifest["graalvmVersion"]})
        for path in self.kit.rglob("*"):
            self.assertFalse(path.is_symlink(), str(path))
            relative = path.relative_to(self.kit).as_posix()
            self.assertFalse(PurePosixPath(relative).is_absolute())
            self.assertNotIn("..", PurePosixPath(relative).parts)
            if path.is_file():
                self.assertNotIn(str(self.checkout).encode(), path.read_bytes(), relative)
                if path.suffix != ".jar":
                    text = path.read_text()
                    self.assertNotRegex(text, r"(?:/Users/|/home/|file:/|[A-Za-z]:\\)")
            if path.suffix == ".jar":
                with zipfile.ZipFile(path) as archive:
                    for entry in archive.infolist():
                        self.assertFalse(entry.filename.startswith("/"), entry.filename)
                        self.assertNotIn("..", PurePosixPath(entry.filename).parts)
                        self.assertNotIn(str(self.checkout).encode(), archive.read(entry), f"{relative}!{entry.filename}")

    def test_repeated_real_assembly_is_byte_identical(self):
        def inventory():
            return {
                path.relative_to(self.kit).as_posix(): (
                    hashlib.sha256(path.read_bytes()).hexdigest(), stat.S_IMODE(path.stat().st_mode)
                )
                for path in self.kit.rglob("*") if path.is_file()
            }

        before = inventory()
        self.assertTrue(before)
        self.assertIn("SLOTH_JAR", os.environ)
        log = Path(os.environ.get("HISTMERSION_KIT_BUILD_LOG", self.checkout / "target/relink-kit-rebuild.log"))
        with log.open("w") as output:
            result = subprocess.run(
                ["sbt", "--client", "server/relinkKit"], cwd=self.checkout,
                stdout=output, stderr=subprocess.STDOUT, timeout=900,
            )
        self.assertEqual(result.returncode, 0, log.read_text()[-8000:])
        self.assertEqual(inventory(), before)

    def test_relocated_jvm_answers_health_on_port_zero(self):
        database = os.environ.get("HISTMERSION_TEST_DB_URL", "jdbc:postgresql://127.0.0.1:55473/histmersion_m11_s3_test")
        self.assertRegex(database, r"^jdbc:postgresql://127\.0\.0\.1:55473/[A-Za-z0-9_]+_test$")
        with tempfile.TemporaryDirectory(dir=self.checkout / "target") as temporary:
            root = Path(temporary) / "relocated install"
            shutil.copytree(self.kit, root / "kit")
            (root / "bin").mkdir()
            (root / "libexec").mkdir()
            (root / "config").mkdir()
            (root / "config/histmersion.conf").write_text("")
            (Path(temporary) / "home").mkdir()
            shutil.copyfile(self.checkout / "scripts/bundle/server-jvm.sh", root / "bin/histmersion-server-jvm")
            shutil.copyfile(self.checkout / "scripts/bundle/kit-common.sh", root / "libexec/kit-common.sh")
            environment = {
                key: value for key, value in os.environ.items()
                if not key.startswith("HISTMERSION_")
            }
            environment.update(
                HOME=str(Path(temporary) / "home"), HISTMERSION_JAVA_HOME=os.environ["JAVA_HOME"],
                HISTMERSION_DATA_DIR=str(root / "data"), HISTMERSION_CONFIG=str(root / "config/histmersion.conf"),
                HISTMERSION_DB_URL=database, HISTMERSION_PORT="0", HISTMERSION_BIND="127.0.0.1",
                HISTMERSION_RUNTIME="false", HISTMERSION_INIT_AUTO="false",
                HISTMERSION_CONVERTER_URL="http://127.0.0.1:1", HISTMERSION_LOG_DIR=str(root / "logs"),
                HISTMERSION_SHUTDOWN_GRACE="0",
                HISTMERSION_JVM_OPTS=f"-Xmx1g -Duser.home={Path(temporary) / 'home'}",
                XDG_CACHE_HOME=str(root / "cache"), XDG_CONFIG_HOME=str(root / "config"),
                XDG_DATA_HOME=str(root / "data"),
            )
            log = root / "server.log"
            with log.open("w") as output:
                process = subprocess.Popen(
                    ["/bin/bash", str(root / "bin/histmersion-server-jvm")], cwd=root,
                    env=environment, stdout=subprocess.PIPE, stderr=output,
                )
                try:
                    selector = selectors.DefaultSelector()
                    selector.register(process.stdout, selectors.EVENT_READ)
                    deadline = time.monotonic() + 180
                    captured = []
                    port = None
                    while time.monotonic() < deadline and process.poll() is None:
                        for key, _ in selector.select(timeout=1):
                            line = os.read(key.fd, 65536).decode(errors="replace")
                            captured.append(line)
                            match = re.search(r"Histmersion listening on .*port (\d+)", "".join(captured))
                            if match:
                                port = int(match.group(1))
                                break
                        if port is not None:
                            break
                    self.assertIsNotNone(port, "".join(captured) + log.read_text())
                    self.assertGreater(port, 0)
                    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
                    with opener.open(f"http://127.0.0.1:{port}/api/health", timeout=10) as response:
                        self.assertEqual(response.status, 200)
                        self.assertTrue(response.read())
                finally:
                    process.terminate()
                    try:
                        process.wait(timeout=30)
                    except subprocess.TimeoutExpired:
                        process.kill()
                        process.wait(timeout=10)
                    process.stdout.close()
                    selector.close()


if __name__ == "__main__":
    unittest.main()
