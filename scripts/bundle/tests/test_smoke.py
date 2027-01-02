import contextlib
import http.server
import io
import json
import os
from pathlib import Path
import socket
import sys
import tempfile
import threading
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import smoke


SETTINGS = Path(__file__).resolve().parents[1] / "smoke.json"


class SettingsTest(unittest.TestCase):
    def test_every_port_comes_from_the_settings_file_and_the_environment_overrides_it(self):
        written = smoke.read_settings(SETTINGS, {})
        self.assertEqual(written["database-port"], 55473)
        chosen = smoke.read_settings(SETTINGS, {
            "HISTMERSION_SMOKE_HTTP_PORT": "18555",
            "HISTMERSION_SMOKE_LIVE_PORTS": "8000, 5433 8100 9000",
            "HISTMERSION_SMOKE_SCRATCH": "/tmp/elsewhere",
        })
        self.assertEqual(chosen["http-port"], 18555)
        self.assertEqual(chosen["live-ports"], [8000, 5433, 8100, 9000])
        self.assertEqual(chosen["scratch"], "/tmp/elsewhere")
        self.assertEqual(chosen["converter-port"], written["converter-port"])

    def test_the_script_names_no_port_of_its_own(self):
        source = (SETTINGS.parent / "smoke.py").read_text()
        for port in ("8000", "5433", "8100", "18000", "18100", "55473", "15433"):
            self.assertNotIn(port, source)


class GuardTest(unittest.TestCase):
    def setUp(self):
        self.settings = smoke.read_settings(SETTINGS, {})
        self.home = Path("/Users/someone")

    def test_live_ports_the_test_cluster_and_duplicates_are_refused(self):
        for ports in ([8000, 18100], [18000, 5433], [18000, 8100], [18000, 55473], [18000, 18000], [80, 18100]):
            with self.assertRaises(smoke.Refused, msg=str(ports)):
                smoke.check_ports(ports, self.settings)
        self.assertEqual(smoke.check_ports([18100, 18000], self.settings), [18000, 18100])

    def test_a_bundle_or_scratch_inside_or_around_the_live_installation_is_refused(self):
        protected = smoke.protected_paths(self.settings, self.home)
        for path in ("/Users/someone/Applications/Histmersion", "/Users/someone/Applications/Histmersion/bin",
                     "/Users/someone/Library/Application Support/Histmersion/plugins",
                     "/Users/someone/.config/histmersion", "/Users/someone/Library/LaunchAgents",
                     "/Users/someone/.local/opt/histmersion", "/Users/someone/Applications"):
            with self.assertRaises(smoke.Refused, msg=path):
                smoke.check_separate(Path(path), protected, "the bundle")
        self.assertEqual(smoke.check_separate(Path("/Users/someone/work/target/bundle/x"), protected, "the bundle"),
                         Path("/Users/someone/work/target/bundle/x").resolve())

    def test_only_a_fresh_smoke_test_database_on_the_test_cluster(self):
        name = smoke.database_name("20261226120000", 4242)
        self.assertEqual(name, "smoke_20261226120000_4242_test")
        url = smoke.check_database_target("127.0.0.1", 55473, name, self.settings)
        self.assertEqual(url, "jdbc:postgresql://127.0.0.1:55473/smoke_20261226120000_4242_test")
        for host, port, database in (("127.0.0.1", 5433, name), ("localhost", 55473, name),
                                     ("127.0.0.1", 55473, "histmersion"), ("127.0.0.1", 55473, "histmersion_test"),
                                     ("127.0.0.1", 55473, "smoke_live")):
            with self.assertRaises(smoke.Refused, msg=f"{host}:{port}/{database}"):
                smoke.check_database_target(host, port, database, self.settings)

    def test_the_restore_scratch_and_replaced_names_follow_the_servers_rule(self):
        self.assertEqual(smoke.replacement_names("smoke_1_2_test"),
                         ["smoke_1_2_restoring_test", "smoke_1_2_replaced_test"])
        long = "smoke_" + "x" * 52 + "_test"
        restoring, replaced = smoke.replacement_names(long)
        self.assertEqual(len(restoring), 63)
        self.assertTrue(restoring.endswith("_restoring_test") and replaced.endswith("_replaced_test"))

    def test_a_port_with_a_listener_is_not_free(self):
        with socket.socket() as listener:
            listener.bind(("127.0.0.1", 0))
            listener.listen()
            self.assertFalse(smoke.port_free(listener.getsockname()[1]))


class EnvironmentTest(unittest.TestCase):
    def test_nothing_of_the_callers_environment_or_the_live_service_leaks_in(self):
        settings = smoke.read_settings(SETTINGS, {})
        scratch = Path("/scratch/run")
        environment = smoke.isolated_environment(
            scratch, scratch / "install", scratch / "data", scratch / "config", settings,
            "jdbc:postgresql://127.0.0.1:55473/smoke_1_2_test", Path("/jdk"), Path("/pg/bin"), 18000, 18100, False,
        )
        self.assertEqual(environment["HOME"], "/scratch/run/home")
        self.assertEqual(environment["HISTMERSION_SERVICE"], "none")
        self.assertEqual(environment["HISTMERSION_SERVICE_LABEL"], "com.histmersion.test.smoke")
        self.assertEqual(environment["HISTMERSION_INSTALL_DIR"], "/scratch/run/install")
        self.assertEqual(environment["HISTMERSION_DATA_DIR"], "/scratch/run/data")
        self.assertEqual(environment["HISTMERSION_RUNTIME"], "false")
        self.assertEqual(environment["HISTMERSION_CONVERTER_URL"], "http://127.0.0.1:1")
        self.assertIn("-Duser.home=/scratch/run/home", environment["HISTMERSION_JVM_OPTS"])
        self.assertIn("-Duser.home=/scratch/run/home", environment["HISTMERSION_CLI_JVM_OPTS"])
        for name, value in environment.items():
            self.assertNotIn("/Users/", value, name)
            self.assertNotIn("Application Support", value, name)
        self.assertFalse(set(environment) & {"HISTMERSION_API_KEY", "HISTMERSION_TOKEN", "SSH_AUTH_SOCK"})
        bundled = smoke.isolated_environment(
            scratch, scratch / "install", scratch / "data", scratch / "config", settings,
            "jdbc:postgresql://127.0.0.1:55473/smoke_1_2_test", None, Path("/pg/bin"), 18000, 18100, True,
        )
        self.assertEqual(bundled["HISTMERSION_RUNTIME"], "true")
        self.assertNotIn("HISTMERSION_CONVERTER_URL", bundled)
        self.assertNotIn("HISTMERSION_JAVA_HOME", bundled)

    def test_the_keyless_cli_has_no_token_and_no_owner_key_beside_its_settings(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            config = root / "config"
            config.mkdir()
            (config / "owner.key").write_text("ab" * 32 + "\n")
            environment = {"HISTMERSION_TOKEN_FILE": str(config / "owner.key"), "HISTMERSION_TOKEN": "x",
                           "HISTMERSION_CONFIG": str(config / "histmersion.conf"), "HOME": str(root / "home")}
            keyless = smoke.keyless_environment(environment, root / "keyless")
            self.assertFalse(set(keyless) & {"HISTMERSION_TOKEN_FILE", "HISTMERSION_TOKEN"})
            settings = Path(keyless["HISTMERSION_CONFIG"])
            self.assertTrue(settings.parent.is_dir())
            self.assertFalse((settings.parent / "owner.key").exists())
            self.assertEqual(keyless["HOME"], str(root / "home"))
            self.assertIn("HISTMERSION_TOKEN_FILE", environment)

    def test_the_fixture_plugin_needs_a_pom_beside_or_inside_its_jar(self):
        with tempfile.TemporaryDirectory() as temporary:
            jar = Path(temporary) / "hello_3-0.1.0.jar"
            with zipfile.ZipFile(jar, "w") as archive:
                archive.writestr("Hello.class", b"")
            self.assertFalse(smoke.fixture_pom(jar))
            jar.with_suffix(".pom").write_text("<project/>")
            self.assertTrue(smoke.fixture_pom(jar))
            jar.with_suffix(".pom").unlink()
            with zipfile.ZipFile(jar, "a") as archive:
                archive.writestr("META-INF/maven/com.example/hello_3/pom.xml", "<project/>")
            self.assertTrue(smoke.fixture_pom(jar))

    def test_the_settings_file_requires_the_key_from_loopback(self):
        text = smoke.smoke_config("ab" * 32)
        self.assertIn('api-key = "' + "ab" * 32 + '"', text)
        self.assertIn("trusted-networks = []", text)
        self.assertIn('authenticated-networks = ["127.0.0.0/8", "::1/128"]', text)


class LiveStateTest(unittest.TestCase):
    def test_a_changed_live_file_service_or_lost_health_is_reported(self):
        with tempfile.TemporaryDirectory() as temporary:
            home = Path(temporary)
            settings = smoke.read_settings(SETTINGS, {})
            config = home / ".config/histmersion"
            config.mkdir(parents=True)
            (config / "histmersion.conf").write_text("histmersion {}\n")
            plugins = home / "Library/Application Support/Histmersion/plugins"
            plugins.mkdir(parents=True)
            (plugins / "own-0.1.0.jar").write_bytes(b"jar")
            bin_dir = home / "Applications/Histmersion/bin"
            bin_dir.mkdir(parents=True)
            (bin_dir / "histmersion-server").write_bytes(b"binary")
            service = {"loaded": True, "lines": ["state = running", "pid = 7"]}
            before = smoke.live_snapshot(settings, home, lambda: service, lambda: 200)
            self.assertEqual(smoke.live_differences(before, smoke.live_snapshot(settings, home, lambda: service,
                                                                               lambda: 200)), [])
            (config / "histmersion.conf").write_text("histmersion { changed = 1 }\n")
            (plugins / "own-0.1.0.jar").write_bytes(b"other")
            (bin_dir / "histmersion-server").write_bytes(b"relinked")
            moved = {"loaded": True, "lines": ["state = running", "pid = 8"]}
            after = smoke.live_snapshot(settings, home, lambda: moved, lambda: None)
            self.assertEqual(smoke.live_differences(before, after),
                             ["install", "data", "config", "service", "health"])

    def test_absent_live_paths_compare_equal(self):
        with tempfile.TemporaryDirectory() as temporary:
            settings = smoke.read_settings(SETTINGS, {})
            state = smoke.live_snapshot(settings, Path(temporary), lambda: {"loaded": False}, lambda: None)
            self.assertEqual(smoke.live_differences(state, state), [])


class AnswersTest(unittest.TestCase):
    def test_tools_list_in_plain_json_and_in_an_event_stream(self):
        answer = {"jsonrpc": "2.0", "id": 1, "result": {"tools": [{"name": "search"}, {"name": "about"}]}}
        self.assertEqual(smoke.mcp_tools(json.dumps(answer)), ["search", "about"])
        self.assertEqual(smoke.mcp_tools("event: message\ndata: " + json.dumps(answer) + "\n\n"), ["search", "about"])
        self.assertEqual(smoke.mcp_tools('{"error": {"code": -32601}}'), [])

    def test_the_backup_archive_is_read_from_the_clis_answer(self):
        self.assertEqual(smoke.found_backup("backup written: histmersion-20261226T101500Z.dump (12 MB)"),
                         "histmersion-20261226T101500Z.dump")
        second = "histmersion-20261226T101500Z-2.dump"
        self.assertEqual(smoke.found_backup(second), second)
        self.assertIsNone(smoke.found_backup("no archive"))

    def test_self_check_verdicts(self):
        said = "WARNING: x\nhello from the capture-checked native server: reference.conf read\n"
        self.assertEqual(smoke.self_check_verdict(said, "server"),
                         "hello from the capture-checked native server: reference.conf read")
        with self.assertRaises(smoke.Failed):
            smoke.self_check_verdict("self-check passed", "CLI")

    def test_health_parts(self):
        self.assertEqual(smoke.health_part('{"status":"ok","converter":"ok"}', "converter"), "ok")
        self.assertIsNone(smoke.health_part('{"status":"ok","converter":null}', "converter"))
        self.assertIsNone(smoke.health_part("<html>", "converter"))

    def test_fixture_notes_carry_their_citekey_and_link(self):
        named = smoke.FIXTURE_SOURCE
        note = smoke.source_note(named, "A title", "One sentence.")
        self.assertTrue(note.startswith(f"---\ncitekey: {named}\n"))
        self.assertIn(f"[[{named}]]", smoke.article_note("smoke_x", named))


class StubServer:
    def __init__(self, key, tools, admits_any_key=False):
        owner = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def log_message(self, *arguments):
                pass

            def admitted(self):
                given = self.headers.get("Authorization")
                return owner.admits_any_key or owner.key is None or given == f"Bearer {owner.key}"

            def answer(self, status, body):
                data = json.dumps(body).encode()
                self.send_response(status)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

            def do_GET(self):
                owner.asked.append(("GET", self.path))
                if not self.admitted():
                    self.answer(401, {"problems": []})
                elif self.path == "/api/health":
                    self.answer(200, {"status": "ok"})
                else:
                    self.answer(404, {"problems": []})

            def do_POST(self):
                owner.asked.append(("POST", self.path))
                length = int(self.headers.get("Content-Length", "0"))
                self.rfile.read(length)
                if not self.admitted():
                    self.answer(401, {"problems": []})
                else:
                    self.answer(200, {"jsonrpc": "2.0", "id": 1,
                                      "result": {"tools": [{"name": name} for name in owner.tools]}})

        self.key = key
        self.tools = tools
        self.admits_any_key = admits_any_key
        self.asked = []
        self.server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)

    def __enter__(self):
        self.thread.start()
        return f"http://127.0.0.1:{self.server.server_address[1]}"

    def __exit__(self, *arguments):
        self.server.shutdown()
        self.server.server_close()


class RemoteTest(unittest.TestCase):
    KEY = "ab" * 32

    def quietly(self, remote):
        with contextlib.redirect_stdout(io.StringIO()):
            return remote.run()

    def test_a_base_url_is_scheme_host_and_port_only(self):
        self.assertEqual(smoke.base_url("http://127.0.0.1:18000/"), "http://127.0.0.1:18000")
        self.assertEqual(smoke.base_url(" https://example.org "), "https://example.org")
        for given in ("127.0.0.1:18000", "http://127.0.0.1:18000/api", "ftp://host", "http://host?x=1", ""):
            with self.assertRaises(smoke.Refused, msg=given):
                smoke.base_url(given)

    def test_the_key_file_must_hold_a_key(self):
        self.assertIsNone(smoke.owner_key(None))
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / "owner.key"
            path.write_text(self.KEY + "\n")
            self.assertEqual(smoke.owner_key(path), self.KEY)
            path.write_text("\n")
            with self.assertRaises(smoke.Refused):
                smoke.owner_key(path)
            with self.assertRaises(smoke.Refused):
                smoke.owner_key(Path(temporary) / "missing.key")

    def test_a_running_server_passes_with_its_key_and_is_sent_only_reads_and_the_mcp_listing(self):
        server = StubServer(self.KEY, ["search"])
        with server as url:
            self.assertEqual(self.quietly(smoke.Remote(url, self.KEY)), 0)
        self.assertEqual(server.asked, [("GET", "/api/health"), ("GET", "/api/health"), ("POST", "/mcp")])

    def test_a_server_that_admits_a_wrong_key_fails(self):
        with StubServer(self.KEY, ["search"], admits_any_key=True) as url:
            self.assertEqual(self.quietly(smoke.Remote(url, self.KEY)), 1)

    def test_no_tools_or_no_server_fails(self):
        with StubServer(self.KEY, []) as url:
            self.assertEqual(self.quietly(smoke.Remote(url, self.KEY)), 1)
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", 0))
            closed = probe.getsockname()[1]
        self.assertEqual(self.quietly(smoke.Remote(f"http://127.0.0.1:{closed}", None)), 1)

    def test_without_a_key_a_trusting_server_passes_and_the_refusal_is_skipped(self):
        server = StubServer(None, ["search"])
        with server as url:
            self.assertEqual(self.quietly(smoke.Remote(url, None)), 0)
        self.assertEqual(server.asked, [("GET", "/api/health"), ("POST", "/mcp")])

    def test_the_command_line_takes_a_bundle_or_a_url(self):
        with contextlib.redirect_stderr(io.StringIO()):
            for arguments in ([], ["bundle", "--url", "http://127.0.0.1:1"], ["bundle", "--key-file", "k"]):
                with self.assertRaises(SystemExit, msg=str(arguments)):
                    smoke.main(arguments)
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(smoke.main(["--url", "not a url"]), 2)


class LayoutTest(unittest.TestCase):
    def test_each_mode_requires_its_programs(self):
        with tempfile.TemporaryDirectory() as temporary:
            bundle = Path(temporary)
            (bundle / "bin").mkdir()
            for name in ("histmersion", "histmersion-server"):
                (bundle / "bin" / name).write_text("#!/bin/sh\n")
                os.chmod(bundle / "bin" / name, 0o755)
            self.assertEqual(smoke.bundle_layout(bundle, "native"), ["bin/histmersion", "bin/histmersion-server"])
            with self.assertRaises(smoke.Refused):
                smoke.bundle_layout(bundle, "jvm")


if __name__ == "__main__":
    unittest.main()
