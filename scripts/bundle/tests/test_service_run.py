import importlib.util
import io
import os
from pathlib import Path
import plistlib
import subprocess
import sys
import tempfile
import unittest
from unittest import mock


SOURCE = Path(__file__).resolve().parents[1]
sys.dont_write_bytecode = True
SCRATCH = SOURCE.parents[1] / "target/bundle/tests"
SCRATCH.mkdir(parents=True, exist_ok=True)


def load(name, file):
    spec = importlib.util.spec_from_file_location(name, SOURCE / file)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


state = load("installer_state", "installer_state.py")
runner = load("service_run", "service_run.py")


class Recorder:
    def __init__(self, active=False, status=0):
        self.active = active
        self.status = status
        self.calls = []

    def __call__(self, argv, **options):
        self.calls.append((argv, options))
        if argv[0] == "launchctl":
            text = "gui/501/com.histmersion.server = {\n\tstate = running\n}\n" if self.active else "\tstate = not running\n"
            return subprocess.CompletedProcess(argv, 0, stdout=text, stderr="")
        if argv[0] == "systemctl":
            return subprocess.CompletedProcess(argv, 0 if self.active else 3, stdout="", stderr="")
        return subprocess.CompletedProcess(argv, self.status)

    def launched(self):
        return [call for call in self.calls if call[0][0] not in ("launchctl", "systemctl")]


class ServiceRunTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="service run ", dir=SCRATCH)
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name).resolve()
        self.install = self.root / "install dir"
        self.data = self.root / "data"
        self.envdir = self.root / "env"
        self.envdir.mkdir()
        (self.envdir / "HISTMERSION_DB_URL").write_text("jdbc:postgresql://127.0.0.1:5433/histmersion")
        (self.envdir / "HISTMERSION_DB_PASS").write_text("s3cret%value")
        (self.envdir / "HISTMERSION_CONFIG").write_text(str(self.root / "my config/histmersion.conf"))
        self.program = str(self.install / "libexec/histmersion-server-verified")
        self.home = {"HOME": str(self.root / "home"), "XDG_CONFIG_HOME": str(self.root / "home/.config")}

    def installed(self, kind, name):
        path = self.root / name
        with mock.patch.dict(os.environ, self.home):
            state.service(kind, path, self.program, self.install, self.data, self.envdir, "label")
        return path

    def ran(self, argv, recorder, system="darwin"):
        out = io.StringIO()
        status = runner.main(argv, environment=self.home, system=system, run=recorder, out=out)
        return status, out.getvalue()

    def test_macos_runs_the_services_program_with_exactly_its_environment(self):
        plist = self.installed("macos", "com.histmersion.server.plist")
        recorder = Recorder(status=0)
        status, out = self.ran(["--service-file", str(plist), "--", "--correct-spans"], recorder)
        self.assertEqual(status, 0)
        [(argv, options)] = recorder.launched()
        self.assertEqual(argv, [self.program, "--correct-spans"])
        self.assertEqual(options["cwd"], str(self.install))
        expected = plistlib.loads(plist.read_bytes())["EnvironmentVariables"]
        self.assertEqual({k: v for k, v in options["env"].items() if k != "PATH"}, expected)
        self.assertEqual(options["env"]["PATH"], runner.DEFAULT_PATH)
        self.assertEqual(options["env"]["HISTMERSION_DATA_DIR"], str(self.data))
        self.assertIn("HISTMERSION_DB_PASS=<hidden, 12 chars>", out)
        self.assertNotIn("s3cret", out)

    def test_linux_reads_the_unit_the_installer_wrote(self):
        unit = self.installed("linux", "histmersion.service")
        recorder = Recorder(status=0)
        status, _ = self.ran(
            ["--platform", "linux", "--service-file", str(unit), "--", "--data-check", "jdbc:x", "/tmp/r.json"],
            recorder,
        )
        self.assertEqual(status, 0)
        [(argv, options)] = recorder.launched()
        self.assertEqual(argv, [self.program, "--data-check", "jdbc:x", "/tmp/r.json"])
        self.assertEqual(options["cwd"], str(self.install))
        self.assertEqual(options["env"]["HISTMERSION_DB_PASS"], "s3cret%value")
        self.assertEqual(options["env"]["HISTMERSION_CONFIG"], str(self.root / "my config/histmersion.conf"))
        self.assertEqual(options["env"]["HOME"], self.home["HOME"])

    def test_a_running_service_is_refused_and_nothing_runs(self):
        for kind, name, system in (("macos", "a.plist", "darwin"), ("linux", "a.service", "linux")):
            with self.subTest(kind=kind):
                path = self.installed(kind, name)
                recorder = Recorder(active=True)
                status, _ = self.ran(["--service-file", str(path), "--", "--correct-spans"], recorder, system)
                self.assertEqual(status, 2)
                self.assertEqual(recorder.launched(), [])

    def test_the_commands_own_exit_status_is_returned(self):
        plist = self.installed("macos", "b.plist")
        status, _ = self.ran(["--service-file", str(plist), "--", "--data-check", "u", "r"], Recorder(status=2))
        self.assertEqual(status, 2)
        status, _ = self.ran(["--service-file", str(plist), "--", "--correct-spans"], Recorder(status=3))
        self.assertEqual(status, 3)

    def test_another_program_runs_under_the_same_environment(self):
        plist = self.installed("macos", "c.plist")
        recorder = Recorder()
        candidate = str(self.root / "candidate/bin/histmersion-server")
        self.ran(["--service-file", str(plist), "--program", candidate, "--", "--correct-spans"], recorder)
        [(argv, options)] = recorder.launched()
        self.assertEqual(argv, [candidate, "--correct-spans"])
        self.assertEqual(options["env"]["HISTMERSION_DB_URL"], "jdbc:postgresql://127.0.0.1:5433/histmersion")

    def test_a_missing_service_file_or_command_is_refused(self):
        recorder = Recorder()
        status, _ = self.ran(["--service-file", str(self.root / "absent.plist"), "--", "--correct-spans"], recorder)
        self.assertEqual(status, 2)
        self.assertEqual(recorder.launched(), [])
        with self.assertRaises(SystemExit):
            runner.parsed(["--service-file", "x"])

    def test_the_default_service_file_follows_the_installer(self):
        self.assertEqual(
            runner.default_file("macos", runner.default_label("macos", {}), self.home),
            Path(self.home["HOME"]) / "Library/LaunchAgents/com.histmersion.server.plist",
        )
        self.assertEqual(
            runner.default_file("linux", runner.default_label("linux", {}), self.home),
            Path(self.home["XDG_CONFIG_HOME"]) / "systemd/user/histmersion.service",
        )
        self.assertEqual(
            runner.default_file("macos", "x", {**self.home, "HISTMERSION_SERVICE_FILE": "/elsewhere.plist"}),
            Path("/elsewhere.plist"),
        )

    def test_an_environment_file_unit_is_refused(self):
        unit = self.root / "old.service"
        unit.write_text("[Service]\nExecStart=/x/histmersion-server\nEnvironmentFile=/x/env\n")
        status, _ = self.ran(["--platform", "linux", "--service-file", str(unit), "--", "--correct-spans"], Recorder())
        self.assertEqual(status, 2)


if __name__ == "__main__":
    unittest.main()
