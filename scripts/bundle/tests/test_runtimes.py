from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import bundle_common as common
import offline_converter
import relocate_scripts
import runtimes


class RuntimeTest(unittest.TestCase):
    def setUp(self):
        (common.ROOT / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(dir=common.ROOT / "target")
        self.work = Path(self.temporary.name)

    def tearDown(self):
        self.temporary.cleanup()

    def write(self, name, data):
        path = self.work / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
        return path

    def models(self):
        root = self.work / "models"
        for family in ("layout", "tableformer", "RapidOcr"):
            self.write(f"models/{family}/weight.onnx", b"x" * 65536)
        return root

    def test_refuse_low_disk_before_starting_a_builder(self):
        with patch.object(common.shutil, "disk_usage", return_value=shutil._ntuple_diskusage(1, 1, common.RESERVE - 1)):
            with patch.object(runtimes, "converter") as builder:
                with self.assertRaisesRegex(ValueError, "keep 15 GiB free"):
                    runtimes.build("converter", self.work / "runtime")
                builder.assert_not_called()
        self.assertFalse((self.work / "runtime").exists())

    def test_builder_failure_removes_only_new_target(self):
        sentinel = self.write("keep", b"preserved")
        with patch.object(runtimes, "postgres", side_effect=ValueError("download failed")):
            with self.assertRaisesRegex(ValueError, "download failed"):
                runtimes.build("postgres", self.work / "runtime")
        self.assertFalse((self.work / "runtime").exists())
        self.assertEqual(sentinel.read_bytes(), b"preserved")
        with self.assertRaisesRegex(ValueError, "already exists"):
            runtimes.build("postgres", self.work)

    def test_only_fresh_nonsymlinked_targets_are_writable(self):
        outside = self.work / "outside"
        outside.mkdir()
        (self.work / "link").symlink_to(outside, target_is_directory=True)
        with self.assertRaisesRegex(ValueError, "symlinked"):
            common.fresh_target(self.work / "link/runtime")
        with self.assertRaisesRegex(ValueError, "below this checkout"):
            common.fresh_target(common.ROOT / "runtime/new")

    def test_model_family_truncation_error_response_and_escape_refusal(self):
        root = self.models()
        self.assertEqual(len(runtimes.model_files(root)), 3)
        weight = root / "layout/weight.onnx"
        weight.write_bytes(b'{"Success":false}' + bytes(65536))
        with self.assertRaisesRegex(ValueError, "returned an error"):
            runtimes.model_files(root)
        weight.write_bytes(b"short")
        with self.assertRaisesRegex(ValueError, "truncated"):
            runtimes.model_files(root)
        weight.unlink()
        with self.assertRaisesRegex(ValueError, "missing model family"):
            runtimes.model_files(root)
        weight.symlink_to(self.write("outside-model", b"x" * 65536))
        with self.assertRaisesRegex(ValueError, "escaping"):
            runtimes.model_files(root)

    def test_disposable_relocation_changes_text_and_binary_without_changing_size(self):
        pg = self.work / "pg"
        pg.mkdir()
        old = "/" + "placeholder" * 30
        (pg / ".prefix").write_text(old + "\n")
        text = self.write("pg/share/extension/postgis.control", (old + "/lib/postgis").encode())
        binary = self.write("pg/bin/postgres", b"ELF\0" + old.encode() + b"/share\0next\0")
        size = binary.stat().st_size
        runtimes.relocate(pg)
        self.assertEqual(text.read_text(), str(pg) + "/lib/postgis")
        self.assertEqual(binary.stat().st_size, size)
        self.assertIn(str(pg).encode() + b"/share\0", binary.read_bytes())
        self.assertNotIn(old.encode(), binary.read_bytes())
        before = common.files(pg)
        runtimes.relocate(pg)
        self.assertEqual(before, common.files(pg))

    def test_binary_prefix_overflow_is_refused_without_advancing_marker(self):
        pg = self.work / "pg"
        pg.mkdir()
        (pg / ".prefix").write_text("/old\n")
        self.write("pg/bin/postgres", b"ELF\0/old/share\0")
        with self.assertRaisesRegex(ValueError, "capacity"):
            runtimes.relocate(pg)
        self.assertEqual((pg / ".prefix").read_text(), "/old\n")

    def test_python_console_scripts_run_after_move_with_space_paths(self):
        bindir = self.work / "before/bin"
        bindir.mkdir(parents=True)
        (bindir / "python3").symlink_to(Path(sys.executable).resolve())
        script = self.write("before/bin/tool", b'#!/unavailable/python3\nimport sys\nprint(sys.argv[1])\n')
        script.chmod(0o755)
        relocate_scripts.main(str(bindir))
        (self.work / "before").rename(self.work / "moved with spaces")
        result = subprocess.run([self.work / "moved with spaces/bin/tool", "relocated"], check=True,
                                capture_output=True, text=True, timeout=30)
        self.assertEqual(result.stdout.strip(), "relocated")

    def test_offline_probe_refuses_external_dns_and_connections(self):
        offline_converter.offline("socket.connect", (None, ("127.0.0.1", 1234)))
        offline_converter.offline("socket.getaddrinfo", ("::1",))
        for event, args in (("socket.connect", (None, ("192.0.2.1", 443))),
                            ("socket.getaddrinfo", ("external.example",))):
            with self.assertRaisesRegex(RuntimeError, "offline converter"):
                offline_converter.offline(event, args)

    def test_converter_notices_bind_models_to_licences_and_content(self):
        self.models()
        for family in ("layout", "tableformer"):
            self.write(f"models/{family}/README.md", b"---\nlicense: apache-2.0\n---\n")
        self.write("python/lib/python3.12/site-packages/rapidocr-1.0.dist-info/licenses/MODEL_LICENSES.md", b"Apache-2.0")
        self.write("python/lib/python3.12/LICENSE.txt", b"PSF licence fixture")
        common.write_json(self.work / "runtime.json", {"pythonVersion": "3.12.16"})
        rows = runtimes.converter_notices(self.work)
        self.assertEqual(len(rows), 4)
        self.assertIn(("python-runtime", "CPython", "3.12.16", "PSF-2.0"), rows)
        self.assertEqual(rows, runtimes.converter_notices(self.work))
        (self.work / "models/layout/README.md").write_text("no licence")
        with self.assertRaisesRegex(ValueError, "model licence missing"):
            runtimes.converter_notices(self.work)

    def test_converter_manifest_is_sealed_after_download_cache_cleanup(self):
        source = self.work / "converter"
        source.mkdir()
        for name in ("app.py", "uv.lock", "pyproject.toml"):
            (source / name).write_text("fixture")
        out = self.work / "output"
        out.mkdir()

        def fake_run(command, **kwargs):
            args = [str(part) for part in command]
            if args[:3] == ["uv", "python", "install"]:
                path = out / ".pbs/cpython-3.12.16/bin"
                path.mkdir(parents=True)
                (path / "python3").write_bytes(b"fixture")
                (out / ".pbs/.lock").touch()
            if "download" in args and "models" in args:
                for family in ("layout", "tableformer", "RapidOcr"):
                    model = out / "models" / family
                    model.mkdir(parents=True)
                    (model / "weight.onnx").write_bytes(b"x" * 65536)
                cache = out / "models/layout/.cache"
                cache.mkdir()
                (cache / "download.lock").touch()
            return subprocess.CompletedProcess(command, 0, stdout=json.dumps({"pythonVersion": "3.12.16", "packages": []}))

        with patch.object(runtimes, "ROOT", self.work), patch.object(runtimes, "run", side_effect=fake_run), \
                patch.object(runtimes, "host_platform", return_value="osx-arm64"):
            result = runtimes.converter(out)
        self.assertEqual(result["pythonVersion"], "3.12.16")
        self.assertFalse((out / "models/layout/.cache").exists())
        self.assertEqual(common.read_json(out / "models.json"), runtimes.model_files(out / "models"))

    def test_disposable_database_proof_rejects_nontarget_inputs(self):
        with self.assertRaisesRegex(ValueError, "disposable target"):
            runtimes.prove_postgres(common.ROOT / "runtime/postgres")

    def test_postgres_proof_stops_after_query_failure(self):
        source = self.work / "source"
        source.mkdir()
        (source / ".prefix").write_text("/" + "placeholder" * 30)
        calls = []

        def fake_run(command, **kwargs):
            calls.append([str(part) for part in command])
            if str(command[0]).endswith("initdb"):
                Path(command[2]).mkdir()
            if str(command[0]).endswith("psql"):
                raise ValueError("query failed")
            return subprocess.CompletedProcess(command, 0)

        with patch("socket.socket"), patch.object(runtimes, "run", side_effect=fake_run):
            with self.assertRaisesRegex(ValueError, "query failed"):
                runtimes.prove_postgres(source)
        self.assertEqual(calls[-1][-1], "stop")
        self.assertIn("histmersion_bundle_test", [part for command in calls for part in command])
        self.assertFalse(any("5432" == part or "55573" == part for command in calls for part in command))

    def test_failed_postgres_shutdown_retains_owned_runtime(self):
        source = self.work / "source"
        source.mkdir()
        (source / ".prefix").write_text("/" + "placeholder" * 30)
        retained = self.work / "retained"
        retained.mkdir()

        def fake_run(command, **kwargs):
            if str(command[0]).endswith("initdb"):
                data = Path(command[2])
                data.mkdir()
                (data / "postmaster.pid").write_text("fixture")
            return subprocess.CompletedProcess(command, 0, stdout='POINT(23 38)\nPOSTGIS="3.6.1"')

        with patch("socket.socket"), patch.object(runtimes.tempfile, "mkdtemp", return_value=str(retained)), \
                patch.object(runtimes, "run", side_effect=fake_run):
            with self.assertRaisesRegex(ValueError, "did not stop cleanly"):
                runtimes.prove_postgres(source)
        self.assertTrue((retained / "data/postmaster.pid").exists())


if __name__ == "__main__":
    unittest.main()
import json
