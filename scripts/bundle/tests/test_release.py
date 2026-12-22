import json
import hashlib
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tempfile
import tarfile
import unittest
from unittest.mock import patch
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import assemble
import bundle_common as common
import release_layout as layout
import runtimes


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        self.checkout = common.ROOT
        (self.checkout / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(dir=self.checkout / "target")
        self.root = Path(self.temporary.name) / "checkout with spaces"
        self.root.mkdir()
        for module in (common, layout, runtimes, assemble):
            self.enterContext(patch.object(module, "ROOT", self.root))
        self.enterContext(patch.dict(os.environ, GITHUB_ACTIONS="true"))
        self.enterContext(patch.object(assemble, "run", side_effect=self.run_command))
        self.commit = "a" * 40
        self.platform = common.host_platform()
        self.inputs = self.root / "target/inputs"
        self.pg = self.root / "target/pg"
        self.converter = self.root / "target/converter"
        self.write("scripts/bundle/graalvm-pins.txt", "25.0.5.1 fixture\n")
        shutil.copyfile(self.checkout / "scripts/bundle/stage-native.sh", self.root / "scripts/bundle/stage-native.sh")
        for name in ("relink", "server-jvm", "signing", "toolchain", "server-verified", "codesign-identity-macos"):
            self.write(f"scripts/bundle/{name}.sh", "#!/bin/sh\nexit 99\n")
        self.write("scripts/bundle/kit-common.sh", "fixture\n")
        for name in layout.INSTALLERS:
            self.write("scripts/bundle/" + name, "fixture\n")
        for name in ("LICENSE", "NOTICE", "converter/app.py", "converter/uv.lock", "runtime/postgres/pixi.lock"):
            self.write(name, "fixture\n")
        for name in ("db/places/01-natural-earth.json", "db/periods/periodo-seed.json", "db/gazetteer/extracts.json"):
            self.write(name, "{}\n")
        self.write("db/gazetteer/testdata/private.json", "must not ship")
        self.write("db/places/build.py", "must not ship")
        subprocess.run(["git", "init", "-q", self.root], check=True)
        subprocess.run(["git", "-C", self.root, "add", "db"], check=True)
        self.write("db/gazetteer/external.ndjson.gz", "untracked extract")
        for name in ("histmersion", "histmersion-server"):
            self.binary("target/inputs/native/" + name)
        for name in ("histmersion-server.build", "histmersion-server.plugin-set.json"):
            self.write("target/inputs/records/" + name, "{}\n")
        self.kit()
        self.maven()
        self.runtime("pg", "postgres")
        self.runtime("converter", "converter")
        dependencies = []
        for scope, names in (("jvm", ["kit/lib/app.jar", "kit/tools/resolver/resolver.jar", "kit/tools/sloth.jar"]),
                             ("native", ["bin/histmersion", "bin/histmersion-server"]),
                             ("web", ["kit/lib/app.jar"])):
            dependencies.append({"scope": scope, "name": scope, "version": "1.0", "license": "MIT", "files": names})
        common.write_json(self.inputs / "dependencies.json", dependencies)
        self.stamp()

    def tearDown(self):
        self.temporary.cleanup()

    def run_command(self, command, **kwargs):
        if command[:3] == ["git", "rev-parse", "HEAD"]:
            return subprocess.CompletedProcess(command, 0, stdout=self.commit + "\n")
        return common.run(command, **kwargs)

    def write(self, name, content, mode=0o644):
        path = self.root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        if isinstance(content, bytes):
            path.write_bytes(content)
        else:
            path.write_text(content)
        path.chmod(mode)
        return path

    def binary(self, name):
        if self.platform == "osx-arm64":
            header = b"\xcf\xfa\xed\xfe" + struct.pack("<I", 0x0100000C) + bytes(56)
        else:
            header = b"\x7fELF\x02\x01" + bytes(12) + struct.pack("<H", 62 if self.platform == "linux-64" else 183) + bytes(44)
        return self.write(name, header, 0o755)

    def jar(self, name, entry="fixture.txt"):
        path = self.write(name, b"")
        with zipfile.ZipFile(path, "w") as archive:
            info = zipfile.ZipInfo(entry, (2026, 1, 1, 0, 0, 0))
            archive.writestr(info, "fixture")

    def kit(self):
        for name in ("lib/app.jar", "tools/resolver/resolver.jar", "tools/sloth.jar"):
            self.jar("target/inputs/kit/" + name)
        for name, value in (("classpath", "app.jar\n"), ("graalvm-version", "25.0.5.1\n"),
                            ("main-class", "com.histmersion.server.Main\n"), ("native-image.args", "--no-fallback\n"),
                            ("kit.json", '{"mainClass":"com.histmersion.server.Main","classpath":["app.jar"],"graalvmVersion":"25.0.5.1","spiVersion":1}\n')):
            self.write("target/inputs/kit/" + name, value)
        self.kit_sums()
        empty = hashlib.sha256(b"").hexdigest()
        self.write("target/inputs/records/histmersion-server.build",
                   f"mode=native\nkit={common.sha(self.inputs / 'kit/SHA256SUMS')}\nplugins={empty}\norigin=ci\n")
        common.write_json(self.inputs / "records/histmersion-server.plugin-set.json",
                          {"digest": empty, "jars": [], "mode": "native", "spiVersion": 1})

    def kit_sums(self):
        kit = self.inputs / "kit"
        self.write("target/inputs/kit/SHA256SUMS", "".join(
            f"{common.sha(kit / name)}  {name}\n" for name in common.files(kit) if name != "SHA256SUMS"))

    def maven(self):
        for artifact in ("histmersion-plugin-api_3", "histmersion-plugin-testkit_3", "histmersion-plugin-platform_3"):
            base = f"target/inputs/maven/com/histmersion/{artifact}/1.0/{artifact}-1.0"
            managed = ""
            if "platform" in artifact:
                managed = "<dependencyManagement><dependencies><dependency><groupId>com.histmersion</groupId><artifactId>histmersion-plugin-api_3</artifactId><version>1.0</version></dependency></dependencies></dependencyManagement>"
            self.write(base + ".pom", f"<project><groupId>com.histmersion</groupId><artifactId>{artifact}</artifactId><version>1.0</version>{managed}</project>")
            if "platform" not in artifact:
                stem = "com/histmersion/plugin/api/Plugin" if "-api_" in artifact else "com/histmersion/plugin/testkit/PluginHarness"
                self.jar(base + ".jar", stem + ".class")
                self.jar(base + "-sources.jar", stem + ".scala")
        repo = self.inputs / "maven"
        for name in common.files(repo):
            self.write("target/inputs/maven/" + name + ".sha256", common.sha(repo / name) + "\n")

    def runtime(self, directory, kind):
        root = self.root / "target" / directory
        if kind == "postgres":
            for name in ("postgres", "pg_ctl", "initdb", "createdb", "psql", "pg_config"):
                self.binary("target/pg/bin/" + name)
            for name in ("postgis", "pg_trgm", "btree_gist"):
                self.write("target/pg/share/extension/" + name + ".control", "fixture")
            self.write("target/pg/.prefix", "/portable-placeholder-prefix\n")
            source = self.root / "runtime/postgres/pixi.lock"
            lock = "pixi.lock"
            names = ("postgresql", "postgis")
        else:
            self.binary("target/converter/python/bin/python3")
            shutil.copyfile(self.root / "converter/app.py", root / "app.py")
            for family in ("layout", "tableformer", "rapidocr"):
                self.write(f"target/converter/models/{family}/weight.onnx", b"x" * 65536)
                self.write(f"target/converter/models/{family}/README.md", "---\nlicense: apache-2.0\n---\n")
            self.write("target/converter/python/lib/python3.12/LICENSE.txt", "PSF licence fixture")
            self.write("target/converter/python/lib/python3.12/site-packages/rapidocr-1.0.dist-info/licenses/MODEL_LICENSES.md", "Apache-2.0")
            common.write_json(root / "models.json", runtimes.model_files(root / "models"))
            source = self.root / "converter/uv.lock"
            lock = "uv.lock"
            names = ("docling", "pymupdf4llm", "pymupdf", "pillow", "uvicorn", "fastapi")
        shutil.copyfile(source, root / lock)
        common.write_json(root / "runtime.json", {"schema": 1, "kind": kind, "platform": self.platform, "pythonVersion": "3.12.16",
                          "lockSha256": common.sha(source), "packages": [
                              {"name": name, "version": "1.0", "license": "MIT"} for name in names]})

    def stamp(self):
        common.write_json(self.inputs / "release-inputs.json", {"schema": 1, "commit": self.commit, "platform": self.platform,
                          "runUrl": "https://github.com/example/project/actions/runs/123", "artifacts": [
                              {"id": i, "name": f"m11-{kind}-{self.platform}", "digest": "sha256:" + "a" * 64}
                              for i, kind in enumerate(("native", "release-support"), 1)],
                          "files": assemble.input_inventory(self.inputs)})

    def build(self, name="release"):
        assemble.assemble(name, self.inputs, self.pg, self.converter)
        return self.root / "target/bundle" / name

    def test_complete_archive_preserves_inputs_and_is_deterministic(self):
        before = common.files(self.inputs)
        stage = self.build()
        record = layout.validate(stage)
        self.assertEqual(record["commit"], self.commit)
        self.assertEqual(before, common.files(self.inputs))
        self.assertFalse((stage / "db/gazetteer/external.ndjson.gz").exists())
        self.assertFalse((stage / "db/gazetteer/testdata").exists())
        self.assertFalse((stage / "db/places/build.py").exists())
        archive = stage.parent / "release.tar.gz"
        digest = common.sha(archive)
        archive.unlink()
        assemble.archive(stage)
        self.assertEqual(digest, common.sha(archive))
        self.assertEqual((stage / "THIRD-PARTY.md").read_text(), assemble.notices(stage))
        self.assertIn("postgresql", assemble.notices(stage))

    def test_refuse_mutated_or_different_head_inputs_before_staging(self):
        self.write("target/inputs/native/histmersion", "changed", 0o755)
        with self.assertRaisesRegex(ValueError, "inventory/digest"):
            self.build()
        self.assertFalse((self.root / "target/bundle/release").exists())
        self.stamp()
        self.commit = "b" * 40
        with self.assertRaisesRegex(ValueError, "different commit"):
            self.build()

    def test_refuse_cross_platform_and_shell_images(self):
        self.write("target/inputs/native/histmersion", "#!/bin/sh\nexit 99\n", 0o755)
        self.stamp()
        with self.assertRaisesRegex(ValueError, "platform mismatch"):
            self.build()

    def test_refuse_missing_kit_maven_and_runtime_inputs(self):
        for path in (self.inputs / "kit/kit.json", next((self.inputs / "maven").rglob("*-sources.jar")), self.pg / "share/extension/postgis.control"):
            with self.subTest(path=path):
                data = path.read_bytes()
                path.unlink()
                self.stamp()
                with self.assertRaises((ValueError, FileNotFoundError)):
                    self.build()
                path.write_bytes(data)
                self.stamp()
        self.assertFalse((self.root / "target/bundle/release").exists())

    def test_refuse_nonempty_maven_jars_without_api_content(self):
        path = next((self.inputs / "maven").rglob("histmersion-plugin-api_3-1.0.jar"))
        self.jar(path.relative_to(self.root))
        Path(str(path) + ".sha256").write_text(common.sha(path) + "\n")
        self.stamp()
        with self.assertRaisesRegex(ValueError, "lacks its API/testkit entry"):
            self.build()

    def test_refuse_checkout_paths_and_unordered_or_uncovered_kit(self):
        self.write("target/inputs/kit/native-image.args", "-H:Path=/home/runner/checkout/target/native\n")
        self.kit_sums()
        self.stamp()
        with self.assertRaisesRegex(ValueError, "checkout path"):
            self.build()
        self.write("target/inputs/kit/native-image.args", "--no-fallback\n")
        self.write("target/inputs/kit/classpath", "app.jar\napp.jar\n")
        self.kit_sums()
        self.stamp()
        with self.assertRaisesRegex(ValueError, "duplicated"):
            self.build()

    def test_refuse_stale_native_records_and_platform_dependency_versions(self):
        build = self.inputs / "records/histmersion-server.build"
        original = build.read_text()
        build.write_text(original.replace("origin=ci", "origin=local"))
        self.stamp()
        with self.assertRaisesRegex(ValueError, "CI build"):
            self.build()
        build.write_text(original)
        pom = next((self.inputs / "maven").rglob("histmersion-plugin-platform_3-1.0.pom"))
        pom.write_text(pom.read_text().replace("<version>1.0</version></dependency>", "<version>2.0</version></dependency>"))
        Path(str(pom) + ".sha256").write_text(common.sha(pom) + "\n")
        self.stamp()
        with self.assertRaisesRegex(ValueError, "platform version differs"):
            self.build()
        self.assertFalse((self.root / "target/bundle/release").exists())

    def test_refuse_empty_or_unlicensed_models(self):
        path = self.converter / "models/layout/weight.onnx"
        path.write_bytes(b'{"Success":false}')
        with self.assertRaisesRegex(ValueError, "truncated"):
            self.build()
        path.write_bytes(b"x" * 65536)
        (self.converter / "models/layout/README.md").write_text("no licence")
        common.write_json(self.converter / "models.json", runtimes.model_files(self.converter / "models"))
        with self.assertRaisesRegex(ValueError, "model licence missing"):
            self.build()
        self.assertFalse((self.root / "target/bundle/release").exists())

    def test_validator_rejects_missing_changed_extra_and_wrong_mode_files(self):
        stage = self.build()
        for mutation in ("missing", "changed", "mode", "extra"):
            with self.subTest(mutation=mutation):
                path = stage / "LICENSE"
                data = path.read_bytes()
                if mutation == "missing":
                    path.unlink()
                elif mutation == "changed":
                    path.write_bytes(b"changed")
                elif mutation == "mode":
                    path.chmod(0o600)
                else:
                    (stage / "db/gazetteer/extract.gz").write_bytes(b"unwanted")
                with self.assertRaises(ValueError):
                    layout.validate(stage)
                path.write_bytes(data)
                path.chmod(0o644)
                (stage / "db/gazetteer/extract.gz").unlink(missing_ok=True)

    def test_self_consistent_manifest_cannot_omit_an_installer_helper(self):
        stage = self.build()
        (stage / "installers/kit-common.sh").unlink()
        record = common.read_json(stage / "release.json")
        record["files"] = {name: info for name, info in common.files(stage).items() if name != "release.json"}
        common.write_json(stage / "release.json", record)
        with self.assertRaisesRegex(ValueError, "missing regular asset: installers/kit-common.sh"):
            layout.validate(stage)

    def test_refuse_existing_and_unsafe_output_without_changing_it(self):
        stage = self.build()
        before = common.files(stage)
        with self.assertRaisesRegex(ValueError, "already exists"):
            self.build()
        self.assertEqual(before, common.files(stage))
        for name in ("../escape", ".hidden", "space name", "/absolute"):
            with self.assertRaisesRegex(ValueError, "unsafe stage"):
                self.build(name)

    def test_assembly_requires_ci(self):
        with patch.dict(os.environ, GITHUB_ACTIONS="false"):
            with self.assertRaisesRegex(ValueError, "only in CI"):
                self.build()

    def test_symlink_escape_is_refused(self):
        (self.inputs / "kit/escape").symlink_to(self.root / "LICENSE")
        with self.assertRaisesRegex(ValueError, "escaping"):
            self.stamp()

    def test_record_ci_artifact_identity_and_refuse_wrong_head(self):
        run = self.write("target/run.json", json.dumps({"head_sha": self.commit, "conclusion": "success",
                          "id": 123, "html_url": "https://github.com/example/project/actions/runs/123"}))
        artifacts = self.write("target/artifacts.json", json.dumps({"artifacts": [
            {"id": i, "name": f"m11-{kind}-{self.platform}", "digest": "sha256:" + "a" * 64, "expired": False,
             "workflow_run": {"id": 123, "head_sha": self.commit}}
            for i, kind in enumerate(("native", "release-support"), 1)]}))
        assemble.record_inputs(self.inputs, run, artifacts)
        record = assemble.input_record(self.inputs)
        self.assertEqual(len(record["artifacts"]), 2)
        self.commit = "b" * 40
        with self.assertRaisesRegex(ValueError, "not green on this head"):
            assemble.record_inputs(self.inputs, run, artifacts)

    def test_artifact_unpack_rejects_traversal_and_preserves_existing_outputs(self):
        download = self.root / "target/download"
        download.mkdir()
        with tarfile.open(download / "native.tar", "w") as archive:
            info = tarfile.TarInfo("../escape")
            archive.addfile(info)
        with self.assertRaisesRegex(ValueError, "unsafe asset"):
            assemble.unpack_inputs(download, self.root / "target/unpack")
        self.assertFalse((self.root / "target/escape").exists())
        self.assertFalse((self.root / "target/unpack").exists())
        sentinel = self.write("target/unpack/keep", b"preserve")
        with self.assertRaisesRegex(ValueError, "already exists"):
            assemble.unpack_inputs(download, self.root / "target/unpack")
        self.assertEqual(sentinel.read_bytes(), b"preserve")


if __name__ == "__main__":
    unittest.main()
