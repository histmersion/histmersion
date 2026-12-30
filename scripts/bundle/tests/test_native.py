import contextlib
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
from unittest.mock import patch
import zipfile


REPO = Path(__file__).resolve().parents[3]
SPEC = importlib.util.spec_from_file_location("native", REPO / "scripts/bundle/native.py")
NATIVE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(NATIVE)


class NativeTests(unittest.TestCase):
    def setUp(self):
        (REPO / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(prefix="native tests ", dir=REPO / "target")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.resources = self.root / "modules/app/src/main/resources/META-INF/native-image/com.histmersion/app"
        self.resources.mkdir(parents=True)
        self.metadata = self.resources / "reachability-metadata.json"
        self.metadata.write_text('{"resources": []}')

    def test_metadata_refuses_every_legacy_file_recursively(self):
        self.assertEqual(NATIVE.metadata(self.root), [self.metadata])
        nested = self.resources / "agent-pid1"
        nested.mkdir()
        for name in NATIVE.LEGACY:
            path = nested / name
            path.write_text("{}")
            with self.assertRaisesRegex(ValueError, "legacy native metadata"):
                NATIVE.metadata(self.root)
            path.unlink()

    def test_metadata_refuses_duplicates_missing_and_invalid_documents(self):
        duplicate = self.resources.parent / "other/reachability-metadata.json"
        duplicate.parent.mkdir()
        duplicate.write_text('{"resources": []}')
        with self.assertRaisesRegex(ValueError, "expected one"):
            NATIVE.metadata(self.root)
        duplicate.unlink()
        for text in ["{}", "[]", '{"reflection": {}}', "bad"]:
            self.metadata.write_text(text)
            with self.assertRaises(ValueError):
                NATIVE.metadata(self.root)
        self.metadata.unlink()
        with self.assertRaisesRegex(ValueError, "expected one"):
            NATIVE.metadata(self.root)

    def test_cache_key_tracks_input_sloth_verifier_and_ordered_hierarchy(self):
        paths = [self.root / name for name in ["input", "sloth", "verifier"]]
        for path in paths:
            path.write_bytes(b"first")
        original = NATIVE.cache_key(*paths, ["a", "b"])
        self.assertEqual(original, NATIVE.cache_key(*paths, ["a", "b"]))
        for path in paths:
            path.write_bytes(b"changed")
            self.assertNotEqual(original, NATIVE.cache_key(*paths, ["a", "b"]))
            path.write_bytes(b"first")
        self.assertNotEqual(original, NATIVE.cache_key(*paths, ["b", "a"]))

    def test_metadata_is_verified_against_packaged_runtime_bytes(self):
        jar = self.root / "app.jar"
        name = "META-INF/native-image/com.histmersion/app/reachability-metadata.json"
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr(name, self.metadata.read_bytes())
        NATIVE.packaged_metadata(self.root, [jar])
        self.metadata.write_text('{"reflection": []}')
        with self.assertRaisesRegex(ValueError, "stale Runtime jar metadata"):
            NATIVE.packaged_metadata(self.root, [jar])
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr("META-INF/native-image/com.histmersion/app/reflect-config.json", "[]")
        with self.assertRaisesRegex(ValueError, "legacy packaged metadata"):
            NATIVE.packaged_metadata(self.root, [jar])

    def jdk(self):
        home = Path(os.environ["JAVA_HOME"]).resolve()
        self.java = home / "bin/java"
        self.javac = home / "bin/javac"
        fake = self.root / "jdk"
        (fake / "bin").mkdir(parents=True)
        (fake / "lib").mkdir()
        (fake / "bin/java").symlink_to(self.java)
        shutil.copyfile(home / "release", fake / "release")
        (fake / "lib/libnative-image-agent.so").touch()
        scripts = self.root / "scripts/bundle"
        scripts.mkdir(parents=True)
        version = dict(line.split("=", 1) for line in (home / "release").read_text().splitlines() if "=" in line)["JAVA_VERSION"]
        (scripts / "graalvm-pins.txt").write_text(version.strip('"') + " fixture fixture fixture\n")
        self.verifier = scripts / "SlothVerify.java"
        shutil.copyfile(REPO / "scripts/bundle/SlothVerify.java", self.verifier)
        self.home = fake

    def jar(self, name, source, extras=()):
        directory = self.root / name
        directory.mkdir()
        java = directory / "Sample.java"
        java.write_text(source)
        sources = [java]
        for filename, text in extras:
            path = directory / filename
            path.write_text(text)
            sources.append(path)
        subprocess.run([str(self.javac), *map(str, sources)], check=True, capture_output=True)
        jar = self.root / (name + ".jar")
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr("Sample.class", (directory / "Sample.class").read_bytes())
        return jar

    def setup_prepare(self):
        self.jdk()
        self.original = self.jar("input", "public class Sample { public Sample() {} }")
        fixture = self.root / "Sloth.java"
        fixture.write_text('''
import java.nio.file.*;
public class Sloth {
  public static void main(String[] args) throws Exception {
    Files.writeString(Path.of(System.getenv("SLOTH_CALLS")), "patch\\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    if (System.getenv("SLOTH_FAIL") != null) System.exit(7);
  }
}
''')
        subprocess.run([str(self.javac), str(fixture)], check=True, capture_output=True)
        self.sloth = self.root / "sloth.jar"
        with zipfile.ZipFile(self.sloth, "w") as archive:
            archive.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nMain-Class: Sloth\n\n")
            archive.writestr("Sloth.class", (self.root / "Sloth.class").read_bytes())
        self.exported = self.root / "app.command"
        self.exported.write_text("\n".join([str(self.home / "bin/native-image"), "--no-fallback", "-cp", str(self.original), "-o", "app", "Sample"]) + "\n")
        self.calls = self.root / "calls"

    def prepare(self):
        with patch.dict(os.environ, {"SLOTH_CALLS": str(self.calls)}), contextlib.redirect_stdout(io.StringIO()):
            return NATIVE.prepare(self.root, self.exported, self.sloth)

    def test_preparation_preserves_sources_order_and_verifies_cache_hits(self):
        self.setup_prepare()
        before = self.original.read_bytes()
        prepared = self.prepare()
        first = prepared.read_text()
        self.assertEqual(before, self.original.read_bytes())
        self.assertEqual(self.calls.read_text(), "patch\n")
        self.assertEqual(self.prepare().read_text(), first)
        self.assertEqual(self.calls.read_text(), "patch\n")
        _, _, copies = NATIVE.command(prepared)
        copies[0].write_bytes(b"corrupt cached output")
        self.prepare()
        self.assertEqual(self.calls.read_text(), "patch\npatch\n")
        self.assertEqual(copies[0].read_bytes(), before)
        with zipfile.ZipFile(self.sloth, "a") as archive:
            archive.writestr("new-version", "changed Sloth")
        self.assertNotEqual(self.prepare().read_text(), first)
        self.assertEqual(self.calls.read_text(), "patch\npatch\npatch\n")

    def test_preparation_keeps_runtime_order_and_same_named_jars_distinct(self):
        self.setup_prepare()
        other = self.root / "other"
        other.mkdir()
        second = other / self.original.name
        shutil.copyfile(self.original, second)
        with zipfile.ZipFile(second, "a") as archive:
            archive.writestr("different", "second")
        text = self.exported.read_text().replace(str(self.original), os.pathsep.join(map(str, [second, self.original])))
        self.exported.write_text(text)
        _, _, copies = NATIVE.command(self.prepare())
        self.assertEqual([NATIVE.digest(p) for p in copies], [NATIVE.digest(second), NATIVE.digest(self.original)])
        self.assertNotEqual(copies[0], copies[1])

    def test_preparation_feeds_tracing_output_to_the_builder_and_checks_its_digest(self):
        self.setup_prepare()
        traced = self.root / "trace"
        traced.mkdir()
        metadata = traced / "reachability-metadata.json"
        metadata.write_text('{"resources": [{"glob": "bundled"}]}')
        with patch.dict(os.environ, {"SLOTH_CALLS": str(self.calls)}), contextlib.redirect_stdout(io.StringIO()):
            prepared = NATIVE.prepare(self.root, self.exported, self.sloth, traced)
        self.assertIn(f"-H:ConfigurationFileDirectories={traced}", prepared.read_text().splitlines())
        metadata.write_text('{"resources": []}')
        with patch.dict(os.environ, {"GITHUB_ACTIONS": "true"}), patch.object(NATIVE.subprocess, "run") as run:
            with self.assertRaisesRegex(ValueError, "metadata no longer matches"):
                NATIVE.build(prepared)
            run.assert_not_called()
        (traced / "reflect-config.json").write_text("[]")
        with self.assertRaisesRegex(ValueError, "only reachability-metadata.json"):
            NATIVE.prepare(self.root, self.exported, self.sloth, traced)

    def test_preparation_refuses_traced_module_resources_the_committed_metadata_lacks(self):
        self.setup_prepare()
        migration = self.root / "modules/app/src/main/resources/db/migration/V9__added.sql"
        migration.parent.mkdir(parents=True)
        migration.write_text("select 1;")
        traced = self.root / "trace"
        traced.mkdir()
        (traced / "reachability-metadata.json").write_text(
            '{"resources": [{"glob": "bundled"}, {"glob": "db/migration/V9__added.sql"}]}')
        with self.assertRaisesRegex(ValueError, "relinked from the kit would lack them; record them: "
                                                "db/migration/V9__added.sql$"):
            NATIVE.prepare(self.root, self.exported, self.sloth, traced)
        self.assertFalse(self.exported.with_suffix(".prepared.command").exists())
        for committed in ('{"resources": [{"glob": "db/migration/V9__added.sql"}]}',
                          '{"resources": [{"glob": "db/migration/*"}]}'):
            with self.subTest(committed=committed):
                self.metadata.write_text(committed)
                with patch.dict(os.environ, {"SLOTH_CALLS": str(self.calls)}), \
                        contextlib.redirect_stdout(io.StringIO()):
                    self.assertTrue(NATIVE.prepare(self.root, self.exported, self.sloth, traced).is_file())

    def test_patch_failure_publishes_neither_command_nor_cache_receipt(self):
        self.setup_prepare()
        self.exported.with_suffix(".prepared.command").write_text("stale")
        with patch.dict(os.environ, {"SLOTH_FAIL": "1"}):
            with self.assertRaises(subprocess.CalledProcessError):
                self.prepare()
        self.assertFalse(self.exported.with_suffix(".prepared.command").exists())
        self.assertEqual(list((self.root / "target/native/sloth-cache").rglob("*.sha256")), [])

    def test_verification_failure_never_publishes_a_command_or_receipt(self):
        self.setup_prepare()
        with patch.object(NATIVE, "verify", side_effect=ValueError("verification refused")):
            with self.assertRaisesRegex(ValueError, "verification refused"):
                self.prepare()
        self.assertFalse(self.exported.with_suffix(".prepared.command").exists())
        self.assertEqual(list((self.root / "target/native/sloth-cache").rglob("*.sha256")), [])

    def test_native_build_is_refused_outside_ci_and_the_owners_mac_before_running_a_tool(self):
        for host in (None, "lane"):
            with patch.dict(os.environ, {"GITHUB_ACTIONS": "false"}):
                os.environ.pop("HISTMERSION_NATIVE_HOST", None)
                if host is not None:
                    os.environ["HISTMERSION_NATIVE_HOST"] = host
                with self.assertRaisesRegex(ValueError, "only on the owner's Mac"):
                    NATIVE.build(self.root / "absent.command")

    def test_native_build_runs_on_the_owners_mac_outside_ci(self):
        with patch.dict(os.environ, {"GITHUB_ACTIONS": "false", "HISTMERSION_NATIVE_HOST": "owner-mac"}):
            with self.assertRaises(FileNotFoundError):
                NATIVE.build(self.root / "absent.command")

    def test_build_rechecks_verified_receipts_before_invoking_any_builder(self):
        self.setup_prepare()
        prepared = self.prepare()
        _, _, copies = NATIVE.command(prepared)
        copies[0].write_bytes(b"corrupt")
        with patch.dict(os.environ, {"GITHUB_ACTIONS": "true"}), patch.object(NATIVE.subprocess, "run") as run:
            with self.assertRaises((ValueError, zipfile.BadZipFile)):
                NATIVE.build(prepared)
            run.assert_not_called()

    def test_build_records_fake_binary_identity_and_requires_self_check_success(self):
        self.setup_prepare()
        self.exported.write_text(self.exported.read_text().replace(
            "\n--no-fallback\n", "\n--no-fallback\n-J-Xmx12g\n--parallelism=2\n-J-XX:+UseParallelGC\n"))
        prepared = self.prepare()
        binary = self.root / "fake-binary"
        binary.write_bytes(b"fixture bytes, not a native image")
        prepared.write_text(prepared.read_text().replace("\napp\n", f"\n{binary}\n"))
        checked = subprocess.CompletedProcess([], 0, "hello from the capture-checked native fixture", "")
        with patch.dict(os.environ, {"GITHUB_ACTIONS": "true", "HISTMERSION_NATIVE_HEAD": "fixture-head"}):
            with patch.object(NATIVE.subprocess, "run", return_value=checked) as run:
                with contextlib.redirect_stdout(io.StringIO()):
                    NATIVE.build(prepared)
                self.assertEqual(run.call_count, 2)
                self.assertEqual(run.call_args.args[0], [str(binary), "--self-check"])
            evidence = json.loads(binary.with_suffix(".evidence.json").read_text())
            self.assertEqual(evidence["head"], "fixture-head")
            self.assertEqual(evidence["sha256"], NATIVE.digest(binary))
            self.assertEqual(evidence["builderOptions"],
                             ["--no-fallback", "-J-Xmx12g", "--parallelism=2", "-J-XX:+UseParallelGC"])
            checked.stdout = "self-check did not finish"
            with patch.object(NATIVE.subprocess, "run", return_value=checked), contextlib.redirect_stdout(io.StringIO()):
                with self.assertRaisesRegex(ValueError, "did not complete"):
                    NATIVE.build(prepared)

    def test_builder_options_are_the_flags_before_the_classpath_without_checkout_paths(self):
        arguments = ["/graalvm/bin/native-image", "-H:ConfigurationFileDirectories=/checkout/target/traces",
                     "--no-fallback", "--parallelism=2", "-cp", "/checkout/a.jar", "-o", "/checkout/app", "Main"]
        self.assertEqual(NATIVE.builder_options(arguments, arguments.index("-cp") + 1),
                         ["--no-fallback", "--parallelism=2"])

    def test_tracing_uses_the_pinned_runtime_jars_and_one_consolidated_output(self):
        self.setup_prepare()
        output = self.root / "trace"
        def agent(arguments, **options):
            self.assertEqual(arguments[-3:], [str(self.original), "Sample", "--self-check"])
            self.assertIn("config-output-dir", arguments[1])
            self.assertEqual(options["env"]["HISTMERSION_CONFIG"], str(output / "unused.conf"))
            (output / "reachability-metadata.json").write_text('{"reflection": []}')
        with patch.object(NATIVE.subprocess, "run", side_effect=agent):
            NATIVE.trace(self.root, self.exported, output)
        output = self.root / "merged"
        def merge(arguments, **options):
            self.assertIn("config-merge-dir", arguments[1])
            self.assertEqual((output / "reachability-metadata.json").read_bytes(), self.metadata.read_bytes())
            (output / "reflect-config.json").write_text("[]")
        with patch.object(NATIVE.subprocess, "run", side_effect=merge):
            with self.assertRaisesRegex(ValueError, "only reachability-metadata.json"):
                NATIVE.trace(self.root, self.exported, output, self.metadata)

    def test_command_refuses_directories_and_pin_mismatch(self):
        self.setup_prepare()
        self.exported.write_text(f"native-image\n-cp\n{self.root}\nSample\n")
        with self.assertRaisesRegex(ValueError, "only existing Runtime jars"):
            NATIVE.command(self.exported)
        (self.home / "release").write_text('JAVA_VERSION="wrong"\n')
        with self.assertRaisesRegex(ValueError, "does not match"):
            NATIVE.pinned(self.root, self.home)

    def test_verifier_restores_corrupt_classes_and_rejects_missing_classes(self):
        self.jdk()
        original = self.jar("original", "public class Sample { public Sample() {} }")
        broken = self.root / "broken.jar"
        with zipfile.ZipFile(broken, "w") as archive:
            archive.writestr("Sample.class", b"invalid class")
        NATIVE.verify(self.java, self.verifier, [broken], [original])
        with zipfile.ZipFile(broken) as archive, zipfile.ZipFile(original) as before:
            self.assertEqual(archive.read("Sample.class"), before.read("Sample.class"))
        with zipfile.ZipFile(broken, "w") as archive:
            archive.writestr("resource", b"no classes")
        with self.assertRaises(subprocess.CalledProcessError):
            NATIVE.verify(self.java, self.verifier, [broken], [original])

    def test_verifier_refuses_unresolved_changed_class_dependencies(self):
        self.jdk()
        extra = [("Missing.java", "public class Missing {}")]
        original = self.jar("before", "public class Sample { public Sample(Missing m) {} }", extra)
        changed = self.jar("after", "public class Sample { public Sample(Missing m) { System.out.println(m); } }", extra)
        with self.assertRaises(subprocess.CalledProcessError):
            NATIVE.verify(self.java, self.verifier, [changed], [original])


if __name__ == "__main__":
    unittest.main()
