import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


class StageNativeTest(unittest.TestCase):
    def setUp(self):
        self.checkout = Path(__file__).resolve().parents[3]
        (self.checkout / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(dir=self.checkout / "target")
        self.root = Path(self.temporary.name) / "checkout with spaces"
        self.root.mkdir()
        self.script = self.root / "scripts/bundle/stage-native.sh"
        self.script.parent.mkdir(parents=True)
        shutil.copyfile(self.checkout / "scripts/bundle/stage-native.sh", self.script)
        self.native = self.root / "target/native"
        for binary in ("histmersion", "histmersion-server"):
            self.write(f"target/native/{binary}", "#!/bin/sh\nexit 99\n", 0o700)
        for script in ("relink", "server-jvm", "signing", "toolchain", "server-verified", "codesign-identity-macos"):
            self.write(f"scripts/bundle/{script}.sh", "#!/bin/sh\nexit 98\n")
        for name in ("LICENSE", "NOTICE", "scripts/bundle/kit-common.sh", "scripts/bundle/graalvm-pins.txt"):
            self.write(name, f"fixture {name}\n")
        for name in ("db/places/01-natural-earth.json", "db/periods/periodo-seed.json", "db/gazetteer/extracts.json"):
            self.write(name, "{}\n")
        self.write("db/places/polities/with spaces.geojson", "{}\n")
        for name in ("db/places/build.py", "db/periods/fetch.sh", "db/gazetteer/testdata/private.json"):
            self.write(name, "excluded\n")
        subprocess.run(["git", "init", "-q", str(self.root)], check=True)
        subprocess.run(["git", "-C", str(self.root), "add", "db"], check=True)
        self.write("db/gazetteer/external.ndjson.gz", "untracked extract\n")
        self.write("db/places/__pycache__/build.pyc", "cached\n")
        self.environment = dict(os.environ, HOME=str(self.root / "home"), HISTMERSION_SERVICE="none")

    def tearDown(self):
        self.temporary.cleanup()

    def write(self, name, text, mode=0o644):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text)
        path.chmod(mode)
        return path

    def run_stage(self, *arguments):
        return subprocess.run(
            ["/bin/bash", str(self.script), *arguments], cwd=self.root,
            env=self.environment, capture_output=True, text=True,
        )

    def inventory(self, directory):
        return {
            str(path.relative_to(directory)): (path.read_bytes(), path.stat().st_mode & 0o777)
            for path in directory.rglob("*") if path.is_file()
        }

    def test_stage_next_artifacts_without_executing_them(self):
        result = self.run_stage("first")
        self.assertEqual(result.returncode, 0, result.stderr)
        dest = self.root / "target/bundle/first"
        self.assertEqual(result.stdout.strip(), str(dest))
        expected = {
            "bin/histmersion", "bin/histmersion-server", "bin/histmersion-relink",
            "bin/histmersion-server-jvm", "bin/histmersion-signing", "bin/histmersion-toolchain",
            "libexec/histmersion-server-verified", "libexec/codesign-identity-macos.sh",
            "libexec/kit-common.sh", "libexec/graalvm-pins.txt", "LICENSE", "NOTICE",
            "db/places/01-natural-earth.json", "db/periods/periodo-seed.json",
            "db/gazetteer/extracts.json", "db/places/polities/with spaces.geojson",
        }
        self.assertEqual(set(self.inventory(dest)), expected)
        for directory in (dest, *(path for path in dest.rglob("*") if path.is_dir())):
            self.assertEqual(directory.stat().st_mode & 0o777, 0o755)
        for name, (content, mode) in self.inventory(dest).items():
            self.assertEqual(mode, 0o755 if name.startswith("bin/") or name in {
                "libexec/histmersion-server-verified", "libexec/codesign-identity-macos.sh",
            } else 0o644, name)
            if name in {"bin/histmersion", "bin/histmersion-server"}:
                self.assertEqual(content, (self.native / Path(name).name).read_bytes())
        self.assertFalse((self.root / "home").exists())

    def test_repeated_staging_has_the_same_content_and_modes(self):
        before = self.inventory(self.native)
        for name in ("first", "second"):
            result = self.run_stage(name, str(self.native))
            self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.inventory(self.root / "target/bundle/first"), self.inventory(self.root / "target/bundle/second"))
        self.assertEqual(before, self.inventory(self.native))

    def test_refuse_existing_output_without_changing_it(self):
        self.assertEqual(self.run_stage("first").returncode, 0)
        dest = self.root / "target/bundle/first"
        self.write("target/bundle/first/keep", "sentinel")
        before = self.inventory(dest)
        result = self.run_stage("first")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("destination already exists", result.stderr)
        self.assertEqual(before, self.inventory(dest))

    def test_refuse_unsafe_names_and_wrong_argument_counts(self):
        for arguments in ((), ("a", "b", "c"), ("",), (".",), ("..",), ("../escape",), ("/absolute",), ("a/b",), ("a\nb",)):
            with self.subTest(arguments=arguments):
                self.assertEqual(self.run_stage(*arguments).returncode, 2)
        self.assertFalse((self.root / "target/bundle").exists())

    def test_refuse_missing_empty_nonexecutable_and_symlinked_binaries(self):
        binary = self.native / "histmersion"
        original = binary.read_text()
        for kind in ("missing", "empty", "nonexecutable", "symlink"):
            with self.subTest(kind=kind):
                binary.unlink()
                if kind == "empty":
                    self.write("target/native/histmersion", "", 0o755)
                elif kind == "nonexecutable":
                    self.write("target/native/histmersion", original)
                elif kind == "symlink":
                    binary.symlink_to(self.native / "histmersion-server")
                result = self.run_stage("first")
                self.assertNotEqual(result.returncode, 0)
                self.assertIn("missing regular executable", result.stderr)
                self.assertFalse((self.root / "target/bundle/first").exists())
                if binary.is_symlink() or binary.exists():
                    binary.unlink()
                self.write("target/native/histmersion", original, 0o700)

    def test_refuse_symlinked_staging_parent_or_destination(self):
        outside = self.root / "outside"
        outside.mkdir()
        bundle = self.root / "target/bundle"
        bundle.symlink_to(outside, target_is_directory=True)
        result = self.run_stage("first")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("staging directory is a symlink", result.stderr)
        self.assertEqual(list(outside.iterdir()), [])
        bundle.unlink()
        bundle.mkdir()
        (bundle / "first").symlink_to(outside, target_is_directory=True)
        self.assertNotEqual(self.run_stage("first").returncode, 0)
        self.assertEqual(list(outside.iterdir()), [])

    def test_failed_copy_removes_only_the_new_stage(self):
        self.write("target/bundle/kept/sentinel", "keep")
        (self.root / "NOTICE").unlink()
        result = self.run_stage("first")
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse((self.root / "target/bundle/first").exists())
        self.assertEqual((self.root / "target/bundle/kept/sentinel").read_text(), "keep")

    def test_refuse_symlinked_target_before_writing_a_stage(self):
        saved = self.root / "saved target"
        (self.root / "target").rename(saved)
        (self.root / "target").symlink_to(saved, target_is_directory=True)
        result = self.run_stage("first", str(saved / "native"))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("staging directory is a symlink", result.stderr)
        self.assertFalse((saved / "bundle").exists())

    def test_missing_tracked_seed_refuses_instead_of_shipping_an_incomplete_payload(self):
        (self.root / "db/periods/periodo-seed.json").unlink()
        result = self.run_stage("first")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("missing regular seed asset", result.stderr)
        self.assertFalse((self.root / "target/bundle/first").exists())

    def test_symlinked_seed_refuses_instead_of_following_it(self):
        seed = self.root / "db/periods/periodo-seed.json"
        seed.unlink()
        seed.symlink_to(self.write("outside.json", "not a seed"))
        result = self.run_stage("first")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("missing regular seed asset", result.stderr)
        self.assertFalse((self.root / "target/bundle/first").exists())


if __name__ == "__main__":
    unittest.main()
