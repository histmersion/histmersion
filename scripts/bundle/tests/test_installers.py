import importlib.util
import json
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
rehearsal = load("macos_rehearsal", "macos-rehearsal.py")


class Fixture(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="installer space ", dir=SCRATCH)
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name).resolve()

    def executable(self, path, text="exit 0\n"):
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("#!/bin/bash\nset -eu\n" + text)
        path.chmod(0o755)


class ConfigTests(Fixture):
    def setUp(self):
        super().setUp()
        self.env = self.root / "env"
        self.env.mkdir()
        self.config = self.root / "config/histmersion.conf"

    def configure(self):
        state.configure(SOURCE / "histmersion.conf.template", self.config, self.env)

    def test_first_install_and_idempotence(self):
        self.configure()
        first = self.config.read_bytes()
        self.assertIn(b'jdbc:postgresql://127.0.0.1:5433/histmersion', first)
        self.configure()
        self.assertEqual(self.config.read_bytes(), first)
        self.assertFalse(self.config.with_suffix(".conf.bak").exists())
        self.assertEqual(self.config.stat().st_mode & 0o777, 0o600)

    def test_explicit_dotted_nested_and_quoted_urls_are_kept(self):
        for text in ['histmersion.db.url = "jdbc:explicit"',
                     'histmersion { db { url: "jdbc:explicit" } }',
                     '"histmersion"."db"."url" = ${DATABASE}',
                     'histmersion.db { "url" = "" }',
                     'histmersion { db.url = "jdbc:explicit" }']:
            with self.subTest(text=text):
                self.config.parent.mkdir(exist_ok=True)
                self.config.write_text(text)
                self.configure()
                self.assertEqual(self.config.read_text(), text)

    def test_missing_url_backup_and_existing_backup_preserved(self):
        self.config.parent.mkdir()
        before = '# histmersion.db.url = "comment"\nhistmersion.server.port = 8888\n'
        self.config.write_text(before)
        backup = self.config.with_suffix(".conf.bak")
        backup.write_text("earlier backup")
        self.configure()
        self.assertEqual(backup.read_text(), "earlier backup")
        self.assertEqual(self.config.with_suffix(".conf.bak.1").read_text(), before)
        self.assertTrue(self.config.read_text().startswith(before))

    def test_environment_url_is_preserved_without_inserting_default(self):
        (self.env / "HISTMERSION_DB_URL").write_text("jdbc:postgresql://127.0.0.1:55473/installer_test")
        self.configure()
        self.assertFalse(state.has_db_url(self.config.read_text()))

    def test_bundled_port_override(self):
        (self.env / "HISTMERSION_PG_PORT").write_text("55473")
        self.configure()
        self.assertIn(":55473/histmersion", self.config.read_text())

    def test_ambiguous_include_or_object_substitution_refuses_without_writing(self):
        for text in ['include "other.conf"', 'histmersion.db = ${database}']:
            with self.subTest(text=text):
                self.config.parent.mkdir(exist_ok=True)
                self.config.write_text(text)
                with self.assertRaises(ValueError):
                    self.configure()
                self.assertEqual(self.config.read_text(), text)

    def test_symlink_refusal(self):
        self.config.parent.mkdir()
        target = self.root / "elsewhere"
        self.config.symlink_to(target)
        with self.assertRaises(ValueError):
            self.configure()
        self.assertFalse(target.exists())


class RehearsalRefusalTests(Fixture):
    def setUp(self):
        super().setUp()
        self.home = self.root / "real-home"
        self.home.mkdir()
        self.scratch = self.home / "Histmersion-rehearsal-s5"
        self.bundle = self.root / "bundle"
        for name in ("bin/histmersion", "bin/histmersion-server", "pg/bin/pg_ctl"):
            self.executable(self.bundle / name)

    def validate(self, **changes):
        args = dict(bundle=self.bundle, scratch=self.scratch, label="com.histmersion.test.s5",
                    database="installer_test", live_home=self.home)
        args.update(changes)
        return rehearsal.validate(**args)

    def test_fresh_home_and_test_label_are_accepted_without_creating_anything(self):
        self.assertEqual(self.validate(), self.bundle)
        self.assertFalse(self.scratch.exists())

    def test_live_and_external_paths_refused(self):
        for path in [self.home, self.home / "Applications/Histmersion", self.home / "Library/LaunchAgents",
                     self.root / "Histmersion-rehearsal-elsewhere", Path("Histmersion-rehearsal-relative"),
                     self.home / "x/../Histmersion-rehearsal-s5"]:
            with self.subTest(path=path), self.assertRaises(ValueError):
                self.validate(scratch=path)

    def test_existing_or_symlink_scratch_refused(self):
        self.scratch.mkdir()
        with self.assertRaises(ValueError):
            self.validate()
        self.scratch.rmdir()
        self.scratch.symlink_to(self.home)
        with self.assertRaises(ValueError):
            self.validate()

    def test_live_or_malformed_labels_refused(self):
        for label in ["com.histmersion.server", "com.histmersion.test", "com.histmersion.test.s5/x", "", "x\n"]:
            with self.subTest(label=label), self.assertRaises(ValueError):
                self.validate(label=label)

    def test_live_and_injected_database_names_refused(self):
        for database in ["histmersion", "x_test?host=live", "x_test/other", "x_test\n", ""]:
            with self.subTest(database=database), self.assertRaises(ValueError):
                self.validate(database=database)

    def test_bundle_in_live_install_or_parent_refused(self):
        for bundle in [self.home, self.home / "Applications/Histmersion", self.home / "Library/LaunchAgents/x"]:
            with self.subTest(bundle=bundle), self.assertRaises(ValueError):
                self.validate(bundle=bundle)

    def test_incomplete_bundle_refused(self):
        (self.bundle / "pg/bin/pg_ctl").unlink()
        with self.assertRaises(ValueError):
            self.validate()

    def test_bundle_symlink_to_live_files_refused(self):
        server = self.bundle / "bin/histmersion-server"
        live = self.home / "Applications/Histmersion/bin/histmersion-server"
        self.executable(live)
        server.unlink()
        server.symlink_to(live)
        with self.assertRaises(ValueError):
            self.validate()


class RehearsalPhaseTests(Fixture):
    def setUp(self):
        super().setUp()
        self.home = self.root / "real-home"
        self.scratch = self.home / "Histmersion-rehearsal-t6"
        self.scratch.mkdir(parents=True, mode=0o700)
        self.env = rehearsal.environment(self.scratch, "com.histmersion.test.t6", "s2_20261227_test",
                                         (18999, 18998, 18997))
        self.state = {"bundle": str(self.root / "bundle"), "database": "s2_20261227_test",
                      "label": "com.histmersion.test.t6", "env": self.env}
        rehearsal.write_state(self.scratch, self.state)
        self.commands = []
        self.loaded = False
        for name, value in (("real_home", lambda: self.home), ("loaded", lambda label: self.loaded)):
            patcher = mock.patch.object(rehearsal, name, value)
            patcher.start()
            self.addCleanup(patcher.stop)
        runner = mock.patch.object(rehearsal.subprocess, "run", side_effect=self.record)
        runner.start()
        self.addCleanup(runner.stop)

    def record(self, command, **kwargs):
        self.commands.append((command, kwargs))
        return subprocess.CompletedProcess(command, 0)

    def test_state_is_private_written_once_and_names_the_scratch_service(self):
        self.assertEqual((self.scratch / "rehearsal.json").stat().st_mode & 0o777, 0o600)
        with self.assertRaises(FileExistsError):
            rehearsal.write_state(self.scratch, self.state)
        self.assertEqual(rehearsal.read_state(self.scratch, self.home), self.state)
        self.assertEqual(rehearsal.plist_of(self.state),
                         self.scratch / "Library/LaunchAgents/com.histmersion.test.t6.plist")
        self.assertNotIn("HISTMERSION_JAVA_HOME", self.env)
        java = rehearsal.environment(self.scratch, "com.histmersion.test.t6", "x_test", (18999, 18998, 18997),
                                     Path("/jdk"))
        self.assertEqual(java["HISTMERSION_JAVA_HOME"], "/jdk")

    def test_a_copy_on_the_test_cluster_is_never_supervised_and_the_converter_is_scratch(self):
        self.assertEqual(self.env["HISTMERSION_DB_URL"], "jdbc:postgresql://127.0.0.1:55473/s2_20261227_test")
        self.assertEqual(self.env["HISTMERSION_PG_PORT"], "18998")
        self.assertEqual(self.env["HISTMERSION_CONVERTER_PORT"], "18997")
        self.assertEqual(self.env["HISTMERSION_PUBLIC_URL"], "http://127.0.0.1:18999")

    def test_a_fresh_cluster_is_the_bundled_one_on_its_scratch_port(self):
        fresh = rehearsal.environment(self.scratch, "com.histmersion.test.t6", "installer_test",
                                      (18999, 18998, 18997), fresh=True)
        self.assertEqual(fresh["HISTMERSION_DB_URL"], "jdbc:postgresql://127.0.0.1:18998/installer_test")
        self.assertEqual(fresh["HISTMERSION_PG_PORT"], "18998")

    def test_live_test_cluster_privileged_or_repeated_ports_are_refused(self):
        for ports in [(8000, 18998, 18997), (18999, 5433, 18997), (18999, 55473, 18997), (18999, 18998, 8100),
                      (18999, 5432, 18997), (18999, 18999, 18997), (18999, 80, 18997)]:
            with self.subTest(ports=ports), self.assertRaises(ValueError):
                rehearsal.environment(self.scratch, "com.histmersion.test.t6", "x_test", ports)
        self.assertEqual(len(set(rehearsal.free_ports())), 3)

    def test_removal_keeps_the_scratch_home_while_its_bundled_cluster_runs(self):
        pid_file = rehearsal.cluster_pid_file(self.env)
        pid_file.parent.mkdir(parents=True)
        pid_file.write_text("4242\n")
        self.assertFalse(rehearsal.cluster_stopped(self.env, 0))
        with mock.patch.object(rehearsal, "cluster_stopped", return_value=False):
            with self.assertRaisesRegex(ValueError, "still running"):
                rehearsal.remove(self.scratch, self.env, "com.histmersion.test.t6")
        self.assertTrue(self.scratch.exists())
        pid_file.unlink()
        self.assertTrue(rehearsal.cluster_stopped(self.env, 0))
        rehearsal.remove(self.scratch, self.env, "com.histmersion.test.t6")
        self.assertFalse(self.scratch.exists())

    def test_state_elsewhere_shared_or_naming_another_service_is_refused(self):
        path = self.scratch / "rehearsal.json"
        for change in ("mode", "label", "home", "service", "place"):
            with self.subTest(change=change):
                broken = json.loads(json.dumps(self.state))
                scratch = self.scratch
                if change == "label":
                    broken["label"] = "com.histmersion.server"
                elif change == "home":
                    broken["env"]["HOME"] = str(self.home)
                elif change == "service":
                    broken["env"]["HISTMERSION_SERVICE_LABEL"] = "com.histmersion.server"
                elif change == "place":
                    scratch = self.root / "Histmersion-rehearsal-t6"
                path.write_text(json.dumps(broken))
                path.chmod(0o644 if change == "mode" else 0o600)
                with self.assertRaises(ValueError):
                    rehearsal.read_state(scratch, self.home)
        path.unlink()
        with self.assertRaisesRegex(ValueError, "no staged rehearsal"):
            rehearsal.read_state(self.scratch, self.home)

    def test_span_correction_runs_under_the_scratch_service_before_it_is_loaded(self):
        self.assertEqual(rehearsal.correct_spans(self.scratch), 0)
        command, kwargs = self.commands[-1]
        self.assertEqual(command[-6:], ["--service-file", str(rehearsal.plist_of(self.state)),
                                        "--label", "com.histmersion.test.t6", "--", "--correct-spans"])
        self.assertTrue(command[2].endswith("service_run.py"))
        self.assertEqual(kwargs["env"], self.env)
        self.loaded = True
        with self.assertRaisesRegex(ValueError, "before it starts"):
            rehearsal.correct_spans(self.scratch)

    def test_start_loads_the_test_plist_and_keeps_it_up_when_unhealthy(self):
        with mock.patch.object(rehearsal, "healthy", return_value=False):
            with self.assertRaisesRegex(ValueError, "stays loaded"):
                rehearsal.start(self.scratch, 1)
        self.assertEqual(self.commands[-1][0][:2], ["/bin/launchctl", "bootstrap"])
        self.assertEqual(self.commands[-1][0][-1], str(rehearsal.plist_of(self.state)))
        self.loaded = True
        with self.assertRaisesRegex(ValueError, "already loaded"):
            rehearsal.start(self.scratch, 1)

    def test_finish_unloads_the_test_label_then_uninstalls(self):
        self.loaded = True
        with mock.patch.object(rehearsal, "remove") as remove:
            rehearsal.finish(self.scratch)
        self.assertEqual(self.commands[-1][0], ["/bin/launchctl", "bootout",
                                                f"gui/{os.getuid()}/com.histmersion.test.t6"])
        remove.assert_called_once_with(self.scratch, self.env, "com.histmersion.test.t6")

    def test_phases_parse_and_stage_requires_its_targets(self):
        with self.assertRaises(SystemExit):
            rehearsal.main(["stage", str(self.root / "bundle")])
        with mock.patch.object(rehearsal, "status", return_value=1) as status:
            self.assertEqual(rehearsal.main(["status", str(self.scratch)]), 1)
        status.assert_called_once_with(self.scratch)


class InstallerTests(Fixture):
    def setUp(self):
        super().setUp()
        self.home = self.root / "home"
        self.home.mkdir()
        self.bundle = self.root / "bundle"
        self.dest = self.home / "app space"
        self.data = self.home / "data"
        self.unit = self.home / ".config/systemd/user/histmersion.service"
        self.fakes = self.root / "fakes"
        self.calls = self.root / "calls"
        self.config = self.home / "custom settings.conf"
        for name in ("bin/histmersion-server", "bin/histmersion", "pg/bin/pg_ctl"):
            self.executable(self.bundle / name)
        self.executable(self.bundle / "bin/histmersion-toolchain",
                        'echo "toolchain $*" >> "$CALLS"\nexit "${TOOLCHAIN_RC:-0}"\n')
        self.executable(self.bundle / "bin/histmersion-relink",
                        'echo "relink $*" >> "$CALLS"\nexit "${RELINK_RC:-0}"\n')
        self.executable(self.fakes / "systemctl", 'echo "systemctl $*" >> "$CALLS"\n'
                        'case "$*" in *is-active*) exit 3;; esac\nexit "${SYSTEMCTL_RC:-0}"\n')
        self.executable(self.fakes / "curl", 'echo "curl $*" >> "$CALLS"\nexit 0\n')
        for name in ("security", "codesign", "launchctl", "native-image"):
            self.executable(self.fakes / name, 'echo "FORBIDDEN $0" >> "$CALLS"\nexit 99\n')
        self.env = {"HOME": str(self.home), "PATH": str(self.fakes) + ":" + os.environ["PATH"], "PYTHONDONTWRITEBYTECODE": "1",
                    "TMPDIR": str(self.root), "CALLS": str(self.calls), "HISTMERSION_INSTALL_DIR": str(self.dest),
                    "HISTMERSION_DATA_DIR": str(self.data), "HISTMERSION_CONFIG": str(self.config),
                    "HISTMERSION_PG_PORT": "55473", "HISTMERSION_PORT": "18765",
                    "HISTMERSION_DB_URL": "jdbc:postgresql://127.0.0.1:55473/installer_test"}

    def install(self, *args, success=True):
        result = subprocess.run(["/bin/bash", str(SOURCE / "install-linux.sh"), str(self.bundle), *args],
                                env=self.env, text=True, capture_output=True, timeout=30)
        self.assertEqual(result.returncode == 0, success, result.stdout + result.stderr)
        return result

    def test_first_install_reinstall_environment_paths_and_uninstall(self):
        value = 'a=1/2; b&c "q" $HOME %literal \\tail'
        self.env["HISTMERSION_AGENTS_PRICES"] = value
        self.install("--prebuilt")
        first = self.config.read_bytes()
        unit_before = self.unit.read_bytes()
        envdir = self.root / "read-env"
        state.linux_environment(self.unit, envdir)
        self.assertEqual((envdir / "HISTMERSION_AGENTS_PRICES").read_text(), value)
        self.assertIn('ExecStart="' + str(self.dest), self.unit.read_text())
        self.assertIn('HOME=' + str(self.home), self.unit.read_text())
        self.assertIn("http://127.0.0.1:18765/api/health", self.calls.read_text())
        self.env.pop("HISTMERSION_AGENTS_PRICES")
        self.install("--prebuilt")
        self.assertEqual(self.config.read_bytes(), first)
        self.assertEqual(self.unit.read_bytes(), unit_before)
        self.assertTrue(self.dest.with_name(self.dest.name + ".old").exists())
        self.assertIn("HISTMERSION_AGENTS_PRICES=", self.unit.read_text())
        self.assertNotIn("FORBIDDEN", self.calls.read_text())
        result = subprocess.run(["/bin/bash", str(SOURCE / "uninstall-linux.sh")], env=self.env,
                                text=True, capture_output=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(self.dest.exists())
        self.assertFalse(self.unit.exists())
        self.assertTrue(self.config.exists())
        self.assertTrue(self.data.exists())
        self.assertFalse((self.home / ".local/bin/histmersion").exists())

    def test_no_start_allows_span_correction(self):
        self.install("--prebuilt", "--no-start")
        self.assertNotIn("enable --now", self.calls.read_text())
        self.assertNotIn("curl", self.calls.read_text())

    def test_local_and_jvm_modes_use_only_fake_toolchain(self):
        for modes, call in [((), "relink --no-restart"), (("--jvm",), "relink --jvm --no-restart")]:
            with self.subTest(modes=modes):
                self.install(*modes, "--no-start")
                self.assertIn(call, self.calls.read_text())

    def test_a_jvm_bundle_installs_in_jvm_mode_whatever_mode_is_asked(self):
        (self.bundle / "bin/histmersion-server.build").write_text("mode=jvm\norigin=ci\n")
        for modes in ((), ("--prebuilt",), ("--jvm",)):
            with self.subTest(modes=modes):
                self.calls.write_text("")
                result = self.install(*modes, "--no-start")
                self.assertIn("relink --jvm --no-restart", self.calls.read_text())
                self.assertNotIn("relink --no-restart", self.calls.read_text())
                if modes != ("--jvm",):
                    self.assertIn("carries no native server image", result.stdout)

    def test_jvm_mode_takes_a_jdk_of_the_kits_major_without_provisioning_graalvm(self):
        (self.bundle / "kit").mkdir()
        (self.bundle / "kit/graalvm-version").write_text("25.0.5.1\n")
        self.executable(self.root / "jdk/bin/java")
        (self.root / "jdk/release").write_text('JAVA_VERSION="25.0.2"\n')
        self.env["HISTMERSION_JAVA_HOME"] = str(self.root / "jdk")
        self.install("--jvm", "--no-start")
        self.assertIn("relink --jvm --no-restart", self.calls.read_text())
        self.assertNotIn("toolchain", self.calls.read_text())

    def test_local_build_flag_is_an_unknown_argument(self):
        result = self.install("--local-build", "--no-start", success=False)
        self.assertEqual(result.returncode, 2)
        self.assertIn("unknown argument '--local-build'", result.stderr)
        self.assertFalse(self.unit.exists())

    def test_failed_local_build_falls_back_to_prebuilt(self):
        self.env["TOOLCHAIN_RC"] = "4"
        result = self.install("--no-start")
        self.assertIn("FALLING BACK", result.stdout)
        self.assertNotIn("relink", self.calls.read_text())

    def test_invalid_mode_and_missing_input_leave_install_untouched(self):
        self.install("--prebuilt", "--no-start")
        original = self.unit.read_bytes()
        self.env["HISTMERSION_BUILD"] = "invalid"
        self.install(success=False)
        self.assertEqual(self.unit.read_bytes(), original)
        self.env.pop("HISTMERSION_BUILD")
        (self.bundle / "pg/bin/pg_ctl").unlink()
        self.install("--prebuilt", success=False)
        self.assertEqual(self.unit.read_bytes(), original)

    def test_failed_signing_restores_previous_bundle_and_never_enables(self):
        self.install("--prebuilt", "--no-start")
        (self.dest / "old-marker").write_text("previous")
        (self.data / "signing").mkdir()
        (self.data / "signing/gpg-key").write_text("configured-test-key")
        before = self.unit.read_bytes()
        self.calls.write_text("")
        self.install("--prebuilt", success=False)
        self.assertEqual(self.unit.read_bytes(), before)
        self.assertTrue((self.dest / "old-marker").exists())
        self.assertNotIn("enable --now", self.calls.read_text())

    def test_systemd_environment_preservation_is_not_shell_execution(self):
        self.unit.parent.mkdir(parents=True)
        self.unit.write_text('[Service]\nEnvironment="HISTMERSION_CORPUS_DIR=$(touch marker); $HOME"\n')
        self.install("--prebuilt", "--no-start")
        self.assertIn("$(touch marker)", self.unit.read_text())
        self.assertFalse((self.root / "marker").exists())

    def test_move_installs_without_copying_source(self):
        self.install("--move", "--prebuilt", "--no-start")
        self.assertFalse(self.bundle.exists())
        self.assertTrue((self.dest / "bin/histmersion-server").exists())

    def test_uninstall_refuses_home_before_service_commands(self):
        self.env["HISTMERSION_INSTALL_DIR"] = str(self.home)
        result = subprocess.run(["/bin/bash", str(SOURCE / "uninstall-linux.sh")], env=self.env, capture_output=True)
        self.assertNotEqual(result.returncode, 0)
        self.assertFalse(self.calls.exists())

    def test_plist_paths_and_environment_are_xml_safe(self):
        envdir = self.root / "env"
        envdir.mkdir()
        (envdir / "HISTMERSION_CORPUS_DIR").write_text('a&b<q>"')
        path = self.root / "test.plist"
        state.service("macos", path, str(self.dest / "a&b"), self.dest, self.data, envdir, "com.histmersion.test.s5")
        result = plistlib.loads(path.read_bytes())
        self.assertEqual(result["EnvironmentVariables"]["HISTMERSION_CORPUS_DIR"], 'a&b<q>"')
        self.assertEqual(result["ProgramArguments"], [str(self.dest / "a&b")])

    def test_systemd_program_can_be_repointed_with_spaces_and_metacharacters(self):
        self.dest = self.home / 'app & $cash %test "quoted"'
        self.env["HISTMERSION_INSTALL_DIR"] = str(self.dest)
        self.install("--prebuilt", "--no-start")
        program = str(self.dest / "libexec/histmersion-server-verified")
        result = subprocess.run(["/bin/bash", "-c", '. "$1"; hk_service_repoint "$2" "$3" ""; hk_service_current_program',
                                 "test", str(SOURCE / "kit-common.sh"), str(self.dest), program],
                                env=dict(self.env, HISTMERSION_SERVICE="systemd", HISTMERSION_SERVICE_FILE=str(self.unit)),
                                text=True, capture_output=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stdout.splitlines()[-1], program)

    def test_local_identity_is_untrusted_by_default_and_idempotent(self):
        imported = self.root / "imported"
        self.env["IMPORTED"] = str(imported)
        self.env["HISTMERSION_KEYCHAIN"] = str(self.root / "test.keychain")
        self.executable(self.fakes / "security", 'echo "security $1" >> "$CALLS"\n'
                        'case "$1" in\nfind-identity) [ -e "$IMPORTED" ] && echo \'  1) ABC "Histmersion Test"\' || true;;\n'
                        'import) touch "$IMPORTED";;\nadd-trusted-cert) exit 98;;\nesac\n')
        for _ in range(2):
            result = subprocess.run(["/bin/bash", str(SOURCE / "codesign-identity-macos.sh"), "Histmersion Test"],
                                    env=self.env, text=True, capture_output=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.calls.read_text().count("security import"), 1)
        self.assertNotIn("add-trusted-cert", self.calls.read_text())


if __name__ == "__main__":
    unittest.main()
