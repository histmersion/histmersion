import hashlib
import importlib.util
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import assemble
import bundle_common as common
import dependencies
import release_layout as layout
import runtimes

CHECKOUT = common.ROOT
SPEC = importlib.util.spec_from_file_location("third_party_licences", CHECKOUT / "scripts/dev/third_party_licences.py")
LICENCES = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(LICENCES)


class Fixture(unittest.TestCase):
    def setUp(self):
        (CHECKOUT / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(dir=CHECKOUT / "target")
        self.root = Path(self.temporary.name) / "checkout with spaces"
        self.root.mkdir()
        for module in (common, layout, runtimes, assemble, dependencies):
            self.enterContext(patch.object(module, "ROOT", self.root))
        self.enterContext(patch.dict(os.environ, HISTMERSION_NATIVE_HOST="owner-mac", GITHUB_ACTIONS="false"))
        self.enterContext(patch.object(assemble, "run", side_effect=self.run_command))
        self.commit = "a" * 40
        self.status = ""
        self.platform = common.host_platform()
        self.inputs = self.root / "target/inputs"
        self.pg = self.root / "target/pg"
        self.converter = self.root / "target/converter"
        self.write("scripts/bundle/graalvm-pins.txt", "25.0.5.1 fixture\n")
        for name in ("stage-native.sh", "kit-common.sh", "cli-jvm.sh", "server-jvm.sh"):
            shutil.copyfile(CHECKOUT / "scripts/bundle" / name, self.root / "scripts/bundle" / name)
        for name in ("relink", "signing", "toolchain", "server-verified", "codesign-identity-macos"):
            self.write(f"scripts/bundle/{name}.sh", "#!/bin/sh\nexit 99\n")
        for name in layout.INSTALLERS:
            if not (self.root / "scripts/bundle" / name).exists():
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
        self.evidence()
        self.kit()
        self.maven()
        self.jar("target/inputs/cli-jvm/lib/001-cli.jar")
        self.write("target/inputs/cli-jvm/classpath", "001-cli.jar\n")
        self.write("target/inputs/cli-jvm/main-class", "com.histmersion.cli.histmersionCli\n")
        self.runtime("pg", "postgres")
        self.runtime("converter", "converter")
        common.write_json(self.inputs / "licences.json", [
            self.licence("app.jar", "com.histmersion:server", ["server"]),
            self.licence("cli.jar", "com.histmersion:cli", ["cli"]),
            self.licence("resolver.jar", "com.histmersion:plugin-resolver", ["resolver"]),
            self.licence("scalajs-library_2.13-1.0.jar", "org.scala-js:scalajs-library_2.13", ["web"]),
            dependencies.sloth_row("fixture")])
        self.stamp()

    def tearDown(self):
        self.temporary.cleanup()

    def licence(self, jar, name, parts):
        return {"jar": jar, "name": name, "version": "1.0", "license": "MIT", "classification": "compatible", "parts": parts}

    def run_command(self, command, **kwargs):
        if command[:3] == ["git", "rev-parse", "HEAD"]:
            return subprocess.CompletedProcess(command, 0, stdout=self.commit + "\n")
        if command[:2] == ["git", "status"]:
            return subprocess.CompletedProcess(command, 0, stdout=self.status)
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

    def evidence(self, directory="target/inputs/native"):
        for name in ("histmersion", "histmersion-server"):
            common.write_json(self.root / directory / (name + ".evidence.json"),
                              {"head": self.commit, "sha256": common.sha(self.root / directory / name)})

    def jar(self, name, entry="fixture.txt"):
        path = self.write(name, b"")
        with zipfile.ZipFile(path, "w") as archive:
            info = zipfile.ZipInfo(entry, (2026, 1, 1, 0, 0, 0))
            archive.writestr(info, "fixture")

    def kit(self):
        self.jar("target/inputs/kit/lib/app.jar", "web/build-id.txt")
        for name in ("tools/resolver/resolver.jar", "tools/sloth.jar"):
            self.jar("target/inputs/kit/" + name)
        for name, value in (("classpath", "app.jar\n"), ("graalvm-version", "25.0.5.1\n"),
                            ("main-class", "com.histmersion.server.Main\n"), ("native-image.args", "--no-fallback\n"),
                            ("tools/resolver/classpath", "resolver.jar\n"), ("excludes", ""),
                            ("kit.json", '{"mainClass":"com.histmersion.server.Main","classpath":["app.jar"],"graalvmVersion":"25.0.5.1"}\n')):
            self.write("target/inputs/kit/" + name, value)
        self.kit_sums()
        self.records()

    def records(self, origin="owner-mac"):
        empty = hashlib.sha256(b"").hexdigest()
        for variant in ("native", "jvm"):
            self.write(f"target/inputs/records/{variant}/histmersion-server.build",
                       f"mode={variant}\nkit={common.sha(self.inputs / 'kit/SHA256SUMS')}\nplugins={empty}\norigin={origin}\n")
            common.write_json(self.inputs / f"records/{variant}/histmersion-server.plugin-set.json",
                              {"digest": empty, "jars": [], "mode": variant, "spiVersion": 24})

    def kit_sums(self):
        kit = self.inputs / "kit"
        self.write("target/inputs/kit/SHA256SUMS", "".join(
            f"{common.sha(kit / name)}  {name}\n" for name in common.files(kit) if name != "SHA256SUMS"))

    def maven(self):
        for artifact in ("histmersion-plugin-api_3", "histmersion-plugin-testkit_3", "histmersion-plugin-platform_3"):
            base = f"target/inputs/maven/com/histmersion/{artifact}/1.0/{artifact}-1.0"
            listed = ""
            if "platform" in artifact:
                listed = "<packaging>pom</packaging><dependencies><dependency><groupId>com.histmersion</groupId><artifactId>histmersion-plugin-api_3</artifactId><version>1.0</version></dependency></dependencies>"
            self.write(base + ".pom", f'<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>com.histmersion</groupId><artifactId>{artifact}</artifactId><version>1.0</version>{listed}</project>')
            if "platform" not in artifact:
                stem = "com/histmersion/plugin/api/Plugin" if "-api_" in artifact else "com/histmersion/plugin/testkit/PluginHarness"
                self.jar(base + ".jar", stem + ".class")
                self.jar(base + "-sources.jar", stem + ".scala")
        repo = self.inputs / "maven"
        for name in common.files(repo):
            self.sidecars(repo / name)

    def sidecars(self, path):
        Path(str(path) + ".sha256").write_text(common.sha(path) + "\n")
        for algorithm in ("sha1", "md5"):
            Path(f"{path}.{algorithm}").write_text(hashlib.new(algorithm, path.read_bytes()).hexdigest())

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

    def stamp(self, origin="owner-mac", variants=("native", "jvm")):
        common.write_json(self.inputs / "release-inputs.json", {"schema": 2, "commit": self.commit, "platform": self.platform,
                          "origin": origin, "spiVersion": 24, "variants": list(variants),
                          "files": assemble.input_inventory(self.inputs)})

    def build(self, name="release", variant="native"):
        assemble.assemble(name, self.inputs, self.pg, self.converter, variant)
        return self.root / "target/bundle" / name


class ReleaseTest(Fixture):
    def test_native_archive_preserves_inputs_and_is_deterministic(self):
        before = common.files(self.inputs)
        stage = self.build()
        record = layout.validate(stage)
        self.assertEqual((record["commit"], record["variant"], record["origin"]), (self.commit, "native", "owner-mac"))
        self.assertEqual(before, common.files(self.inputs))
        self.assertFalse((stage / "db/gazetteer/external.ndjson.gz").exists())
        self.assertFalse((stage / "db/gazetteer/testdata").exists())
        self.assertFalse((stage / "db/places/build.py").exists())
        self.assertFalse((stage / "cli-jvm").exists())
        archive = stage.parent / "release.tar.gz"
        digest = common.sha(archive)
        self.assertEqual((stage.parent / "release.tar.gz.sha256").read_text(), f"{digest}  release.tar.gz\n")
        archive.unlink()
        (stage.parent / "release.tar.gz.sha256").unlink()
        assemble.archive(stage)
        self.assertEqual(digest, common.sha(archive))
        self.assertEqual((stage / "THIRD-PARTY.md").read_text(), assemble.notices(stage))
        self.assertIn("postgresql", assemble.notices(stage))
        shipped = common.read_json(stage / "dependencies.json")
        self.assertIn({"scope": "native", "files": ["bin/histmersion"], "name": "com.histmersion:cli",
                       "version": "1.0", "license": "MIT"}, shipped)

    def test_jvm_release_runs_the_kit_through_the_jvm_launchers(self):
        stage = self.build("release-jvm", "jvm")
        record = layout.validate(stage)
        self.assertEqual(record["variant"], "jvm")
        self.assertEqual(common.sha(stage / "bin/histmersion-server"), common.sha(stage / "bin/histmersion-server-jvm"))
        self.assertEqual(common.sha(stage / "bin/histmersion"), common.sha(self.root / "scripts/bundle/cli-jvm.sh"))
        self.assertIn("mode=jvm", (stage / "bin/histmersion-server.build").read_text())
        shipped = common.read_json(stage / "dependencies.json")
        self.assertFalse(any(row["scope"] == "native" for row in shipped))
        self.assertIn({"scope": "jvm", "files": ["cli-jvm/lib/001-cli.jar"], "name": "com.histmersion:cli",
                       "version": "1.0", "license": "MIT"}, shipped)
        self.assertEqual(common.read_json(stage / "release-inputs.json")["variants"], ["jvm"])

    def test_jvm_release_refuses_a_native_server_or_cli(self):
        stage = self.build("release-jvm", "jvm")
        for name in ("bin/histmersion-server", "bin/histmersion"):
            with self.subTest(name=name):
                original = (stage / name).read_bytes()
                (stage / name).write_bytes(b"#!/bin/sh\nexit 0\n")
                with self.assertRaisesRegex(ValueError, "JVM"):
                    layout.validate(stage, verify_manifest=False)
                (stage / name).write_bytes(original)

    def test_ci_inputs_build_only_the_jvm_release(self):
        self.records("ci")
        shutil.rmtree(self.inputs / "native")
        self.stamp("ci", ["jvm"])
        layout.validate(self.build("release-jvm", "jvm"))
        with self.assertRaisesRegex(ValueError, "no native build"):
            self.build("release-native", "native")

    def test_native_release_from_ci_is_refused_by_the_validator(self):
        stage = self.build()
        for name in ("release.json", "release-inputs.json"):
            record = common.read_json(stage / name)
            record["origin"] = "ci"
            common.write_json(stage / name, record)
        with self.assertRaisesRegex(ValueError, "owner's Mac"):
            layout.validate(stage, verify_manifest=False)

    def test_refuse_mutated_or_different_head_inputs_before_staging(self):
        self.write("target/inputs/native/histmersion", "changed", 0o755)
        with self.assertRaisesRegex(ValueError, "inventory/digest"):
            self.build()
        self.assertFalse((self.root / "target/bundle/release").exists())
        self.stamp()
        self.commit = "b" * 40
        with self.assertRaisesRegex(ValueError, "different commit"):
            self.build()

    def test_refuse_images_without_this_commits_evidence(self):
        self.binary("target/inputs/native/histmersion")
        (self.inputs / "native/histmersion").write_bytes((self.inputs / "native/histmersion").read_bytes() + b"x")
        self.stamp()
        with self.assertRaisesRegex(ValueError, "not built and self-checked from this commit"):
            self.build()

    def test_refuse_cross_platform_and_shell_images(self):
        self.write("target/inputs/native/histmersion", "#!/bin/sh\nexit 99\n", 0o755)
        self.evidence()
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

    def test_refuse_a_stale_maven_sidecar(self):
        sidecar = next((self.inputs / "maven").rglob("*.pom.md5"))
        sidecar.write_text("0" * 32)
        self.stamp()
        with self.assertRaisesRegex(ValueError, "Maven checksum mismatch"):
            self.build()

    def test_refuse_nonempty_maven_jars_without_api_content(self):
        path = next((self.inputs / "maven").rglob("histmersion-plugin-api_3-1.0.jar"))
        self.jar(path.relative_to(self.root))
        self.sidecars(path)
        self.stamp()
        with self.assertRaisesRegex(ValueError, "lacks its API/testkit entry"):
            self.build()

    def test_refuse_checkout_paths_and_unordered_or_uncovered_kit(self):
        self.write("target/inputs/kit/native-image.args", "-H:Path=/home/runner/checkout/target/native\n")
        self.kit_sums()
        self.records()
        self.stamp()
        with self.assertRaisesRegex(ValueError, "checkout path"):
            self.build()
        self.write("target/inputs/kit/native-image.args", "--no-fallback\n")
        self.write("target/inputs/kit/classpath", "app.jar\napp.jar\n")
        self.kit_sums()
        self.records()
        self.stamp()
        with self.assertRaisesRegex(ValueError, "duplicated"):
            self.build()

    def test_refuse_stale_records_and_platform_dependency_versions(self):
        build = self.inputs / "records/native/histmersion-server.build"
        original = build.read_text()
        build.write_text(original.replace("origin=owner-mac", "origin=ci"))
        self.stamp()
        with self.assertRaisesRegex(ValueError, "owner-mac native build"):
            self.build()
        build.write_text(original)
        pom = next((self.inputs / "maven").rglob("histmersion-plugin-platform_3-1.0.pom"))
        pom.write_text(pom.read_text().replace("<version>1.0</version></dependency>", "<version>2.0</version></dependency>"))
        self.sidecars(pom)
        self.stamp()
        with self.assertRaisesRegex(ValueError, "platform version differs"):
            self.build()
        self.assertFalse((self.root / "target/bundle/release").exists())

    def test_refuse_a_platform_pom_that_lists_no_dependencies(self):
        pom = next((self.inputs / "maven").rglob("histmersion-plugin-platform_3-1.0.pom"))
        text = pom.read_text()
        start, end = text.index("<dependencies>"), text.index("</dependencies>") + len("</dependencies>")
        pom.write_text(text[:start] + "<dependencyManagement>" + text[start:end] + "</dependencyManagement>" + text[end:])
        self.sidecars(pom)
        self.stamp()
        with self.assertRaisesRegex(ValueError, "platform POM lists no dependencies"):
            self.build()

    def test_refuse_an_uncovered_jar(self):
        rows = [row for row in common.read_json(self.inputs / "licences.json") if row["jar"] != "resolver.jar"]
        common.write_json(self.inputs / "licences.json", rows)
        self.stamp()
        with self.assertRaisesRegex(ValueError, "does not cover every shipped jar"):
            self.build()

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

    def test_stage_without_runtimes_is_a_smokeable_payload(self):
        assemble.stage_only("smoke-jvm", self.inputs, "jvm")
        stage = self.root / "target/bundle/smoke-jvm"
        for name in ("bin/histmersion", "bin/histmersion-server-jvm", "kit/kit.json", "libexec/kit-common.sh",
                     "cli-jvm/classpath", "db/periods/periodo-seed.json"):
            self.assertTrue((stage / name).is_file(), name)
        self.assertFalse((stage / "pg").exists())

    def test_symlink_escape_is_refused(self):
        (self.inputs / "kit/escape").symlink_to(self.root / "LICENSE")
        with self.assertRaisesRegex(ValueError, "escaping"):
            self.stamp()


class CollectTest(Fixture):
    def setUp(self):
        super().setUp()
        self.built = self.root / "target/built"
        self.built.mkdir(parents=True)
        for name in ("kit", "maven", "native", "licences.json"):
            shutil.move(self.inputs / name, self.built / name)
        rows = common.read_json(self.built / "licences.json")
        common.write_json(self.built / "licences.json",
                          [dict(row, jar="cli_3-1.0.jar") if row["jar"] == "cli.jar" else row for row in rows])
        self.jar("target/out/cli_3-1.0.jar")
        self.write("target/native/histmersion.command",
                   f"java\n-cp\n{self.root / 'target/out/cli_3-1.0.jar'}\n-o\nhistmersion\ncom.histmersion.cli.histmersionCli\n")
        self.write("jdk/bin/java", '#!/bin/sh\nfor a; do last="$a"; done\nprintf "bundled\\t3\\nspi\\t24\\n" > "$last"\n', 0o755)
        shutil.rmtree(self.inputs)

    def collect(self, origin="owner-mac", native=True):
        assemble.collect(self.inputs, self.built / "kit", self.built / "maven", self.root / "target/native/histmersion.command",
                         self.built / "licences.json", origin, self.root / "jdk", self.built / "native" if native else None)

    def test_collected_inputs_assemble_both_variants(self):
        self.collect()
        record = common.read_json(self.inputs / "release-inputs.json")
        self.assertEqual((record["spiVersion"], record["variants"], record["origin"]), (24, ["native", "jvm"], "owner-mac"))
        self.assertEqual((self.inputs / "cli-jvm/classpath").read_text(), "001-cli_3-1.0.jar\n")
        build = (self.inputs / "records/native/histmersion-server.build").read_text()
        self.assertIn("mode=native\n", build)
        self.assertIn("origin=owner-mac\n", build)
        layout.validate(self.build("release", "native"))
        layout.validate(self.build("release-jvm", "jvm"))

    def test_collect_refuses_a_dirty_tree_another_host_or_native_from_ci(self):
        self.status = "?? modules/new.scala\n"
        with self.assertRaisesRegex(ValueError, "uncommitted or untracked"):
            self.collect()
        self.status = ""
        with patch.dict(os.environ, HISTMERSION_NATIVE_HOST=""):
            with self.assertRaisesRegex(ValueError, "HISTMERSION_NATIVE_HOST"):
                self.collect()
        with self.assertRaisesRegex(ValueError, "only in CI"):
            self.collect("ci", native=False)
        with patch.dict(os.environ, GITHUB_ACTIONS="true"):
            with self.assertRaisesRegex(ValueError, "no native image"):
                self.collect("ci")
            self.collect("ci", native=False)
        self.assertEqual(common.read_json(self.inputs / "release-inputs.json")["variants"], ["jvm"])

    def test_a_local_collection_is_jvm_only_and_needs_no_host(self):
        with patch.dict(os.environ, HISTMERSION_NATIVE_HOST=""):
            with self.assertRaisesRegex(ValueError, "no native image"):
                self.collect("local")
            self.collect("local", native=False)
        stage = self.build("release-jvm", "jvm")
        self.assertEqual(layout.validate(stage)["origin"], "local")
        self.assertIn("origin=local", (stage / "bin/histmersion-server.build").read_text())

    def test_collect_refuses_images_of_another_commit(self):
        self.commit = "c" * 40
        with self.assertRaisesRegex(ValueError, "not built and self-checked from this commit"):
            self.collect()
        self.assertFalse(self.inputs.exists())

    def test_collect_refuses_an_inventory_without_one_spi(self):
        self.write("jdk/bin/java", '#!/bin/sh\nfor a; do last="$a"; done\nprintf "bundled\\t3\\n" > "$last"\n', 0o755)
        with self.assertRaisesRegex(ValueError, "single SPI generation"):
            self.collect()
        self.assertFalse(self.inputs.exists())


class DependenciesTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(dir=CHECKOUT / "target")
        self.root = Path(self.temporary.name)
        self.enterContext(patch.object(dependencies, "ROOT", self.root))
        self.poms = {}
        self.licences = type("Licences", (), {
            "maven_artifact": staticmethod(LICENCES.maven_artifact), "pom_licences": staticmethod(LICENCES.pom_licences),
            "pom_parent": staticmethod(LICENCES.pom_parent), "classify": staticmethod(LICENCES.classify),
            "read_pom": staticmethod(lambda cache, coords, repository, filename=None: self.poms[coords]),
        })

    def tearDown(self):
        self.temporary.cleanup()

    def maven(self, group, artifact, version):
        return f"/cache/https/repo1.maven.org/maven2/{group.replace('.', '/')}/{artifact}/{version}/{artifact}-{version}.jar"

    def pom(self, coords, licence=None, parent=None):
        body = f"<licenses><license><name>{licence}</name></license></licenses>" if licence else ""
        if parent:
            body += f"<parent><groupId>{parent[0]}</groupId><artifactId>{parent[1]}</artifactId><version>{parent[2]}</version></parent>"
        self.poms[coords] = f"<project>{body}</project>"

    def test_rows_follow_parent_poms_merge_parts_and_name_first_party_builds(self):
        self.pom(("org.a", "lib_3", "1.0"), parent=("org.a", "parent", "1"))
        self.pom(("org.a", "parent", "1"), "Apache License 2.0")
        server = str(self.root / "target/out/server_3-0.1.jar")
        verified = str(self.root / "target/out/stainless-library_3-0.1.jar")
        rows = dependencies.inventory({"server": [server, verified, self.maven("org.a", "lib_3", "1.0")],
                                       "cli": [self.maven("org.a", "lib_3", "1.0")], "web": ["/classes/web"]},
                                      self.licences, "/cache")
        by_jar = {row["jar"]: row for row in rows}
        self.assertEqual(by_jar["lib_3-1.0.jar"]["parts"], ["server", "cli"])
        self.assertEqual(by_jar["lib_3-1.0.jar"]["license"], "Apache License 2.0")
        self.assertEqual(by_jar["server_3-0.1.jar"]["license"], dependencies.FIRST_PARTY)
        self.assertTrue(by_jar["stainless-library_3-0.1.jar"]["license"].startswith("Apache-2.0"))
        self.assertEqual([row["jar"] for row in rows], sorted(by_jar))

    def test_unstated_licence_is_said_and_incompatible_or_unknown_jars_are_refused(self):
        self.pom(("org.b", "quiet", "1"))
        rows = dependencies.inventory({"server": [self.maven("org.b", "quiet", "1")]}, self.licences, "/cache")
        self.assertEqual(rows[0]["license"], dependencies.UNSTATED)
        self.pom(("org.c", "closed", "1"), "Proprietary")
        with self.assertRaisesRegex(ValueError, "incompatible"):
            dependencies.inventory({"server": [self.maven("org.c", "closed", "1")]}, self.licences, "/cache")
        with self.assertRaisesRegex(ValueError, "neither first-party nor a Maven artifact"):
            dependencies.inventory({"server": ["/elsewhere/unknown.jar"]}, self.licences, "/cache")

    def test_shipped_maps_parts_to_files_per_variant(self):
        kit = self.root / "kit"
        (kit / "lib").mkdir(parents=True)
        (kit / "tools/resolver").mkdir(parents=True)
        with zipfile.ZipFile(kit / "lib/server.jar", "w") as jar:
            jar.writestr("web/build-id.txt", "id")
        (kit / "classpath").write_text("server.jar\n")
        (kit / "tools/resolver/classpath").write_text("resolver.jar\n")
        rows = [{"jar": "server.jar", "name": "s", "version": "1", "license": "MIT", "parts": ["server", "cli"]},
                {"jar": "resolver.jar", "name": "r", "version": "1", "license": "MIT", "parts": ["resolver"]},
                {"jar": "js.jar", "name": "js", "version": "1", "license": "MIT", "parts": ["web"]}]
        native = dependencies.shipped(rows, kit, "native", {})
        self.assertEqual({(row["scope"], tuple(row["files"])) for row in native}, {
            ("jvm", ("kit/lib/server.jar",)), ("native", ("bin/histmersion-server",)), ("native", ("bin/histmersion",)),
            ("jvm", ("kit/tools/resolver/resolver.jar",)), ("web", ("kit/lib/server.jar",))})
        jvm = dependencies.shipped(rows, kit, "jvm", {"server.jar": "001-server.jar"})
        self.assertIn(("jvm", ("cli-jvm/lib/001-server.jar",)), {(row["scope"], tuple(row["files"])) for row in jvm})
        self.assertFalse(any(row["scope"] == "native" for row in jvm))
        self.assertEqual(jvm, dependencies.shipped(list(reversed(rows)), kit, "jvm", {"server.jar": "001-server.jar"}))


if __name__ == "__main__":
    unittest.main()
