import contextlib
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import build_parts
import mcp_json
import test_db
import test_run

ROOT = build_parts.ROOT
GRAPH = """[info] loading
HM-PART\tmodel\tmodules/model\tmodules/model\t
HM-PART\tmodel-js\tmodules/model/js\tmodules/model\t
HM-PART\tinfra\tmodules/infra\tmodules/infra\tmodel
HM-PART\tserver\tmodules/server\tmodules/server\tinfra
HM-PART\tweb\tmodules/web\tmodules/web\tmodel-js
HM-PART\tarchitecture\tmodules/architecture\tmodules/architecture\tserver
"""


class MetadataTest(unittest.TestCase):
    def setUp(self):
        self.parts = build_parts.parse(GRAPH)

    def test_shared_sources_select_both_platforms_and_transitive_dependents(self):
        self.assertEqual(build_parts.affected(["modules/model/src/main/scala/A.scala"], self.parts),
                         sorted(self.parts))

    def test_infra_does_not_select_unrelated_web(self):
        self.assertEqual(build_parts.affected(["modules/infra/src/test/scala/A.scala"], self.parts),
                         ["architecture", "infra", "server"])

    def test_union_is_order_independent_and_idempotent(self):
        a = "modules/infra/A.scala"
        b = "modules/web/B.scala"
        self.assertEqual(build_parts.affected([a, b, a], self.parts),
                         build_parts.affected([b, a], self.parts))

    def test_unknown_module_build_and_inputs_select_everything(self):
        for path in ["modules/new/X.scala", "project/X.scala", "db/places/seed.json", ".sdkmanrc", "new.file"]:
            self.assertEqual(build_parts.affected([path], self.parts), sorted(self.parts), path)

    def test_docs_and_scripts_have_no_scala_part(self):
        self.assertEqual(build_parts.affected(["docs/page.md", "scripts/dev/docs.sh", "rewrite/m11/acceptance.md"], self.parts), [])

    def test_metadata_refuses_empty_duplicate_unknown_edges_and_shell_syntax(self):
        for text in ["", GRAPH + GRAPH, GRAPH.replace("infra\tmodel", "infra\tmissing"),
                     GRAPH.replace("HM-PART\tweb\t", "HM-PART\tweb; clean\t")]:
            with self.assertRaises(ValueError):
                build_parts.parse(text)

    def test_git_includes_committed_staged_unstaged_and_untracked_space_paths(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            def git(*args):
                return subprocess.run(["git", *args], cwd=root, capture_output=True, check=True)
            git("init", "-q")
            git("config", "user.name", "Fixture")
            git("config", "user.email", "fixture@example.invalid")
            git("config", "commit.gpgsign", "false")
            (root / "a").write_text("base")
            git("add", ".")
            git("commit", "-qm", "Base")
            base = git("rev-parse", "HEAD").stdout.decode().strip()
            (root / "a").write_text("committed")
            git("commit", "-qam", "Change")
            (root / "staged space").touch()
            git("add", ".")
            (root / "a").write_text("unstaged")
            (root / "untracked space").touch()
            with patch.object(build_parts, "ROOT", root):
                self.assertEqual(build_parts.changed(base), ["a", "staged space", "untracked space"])


class McpTest(unittest.TestCase):
    def test_url_path_and_trailing_slash(self):
        for url in ["https://example.invalid/research", "https://example.invalid/research/",
                    "https://example.invalid/research///"]:
            self.assertEqual(mcp_json.endpoint(url), "https://example.invalid/research/mcp")
        self.assertEqual(mcp_json.endpoint("http://[::1]:8000"), "http://[::1]:8000/mcp")

    def test_json_round_trip_and_repeat_are_identical(self):
        with tempfile.TemporaryDirectory() as directory:
            url = 'https://example.invalid/a"b'
            mcp_json.write(directory, url, "the-key")
            root = Path(directory)
            first = (root / ".mcp.json").read_bytes()
            self.assertEqual(first, (root / "plugin/.mcp.json").read_bytes())
            server = json.loads(first)["mcpServers"]["histmersion"]
            self.assertEqual(server["url"], url + "/mcp")
            self.assertEqual(server["headers"], {"Authorization": "Bearer the-key"})
            self.assertEqual((root / ".mcp.json").stat().st_mode & 0o777, 0o600)
            mcp_json.write(directory, url, "the-key")
            self.assertEqual(first, (root / ".mcp.json").read_bytes())

    def test_the_key_is_the_variable_else_the_assistant_key_beside_the_settings(self):
        with tempfile.TemporaryDirectory() as directory:
            config = Path(directory) / "histmersion"
            config.mkdir()
            environment = {"HOME": directory, "XDG_CONFIG_HOME": directory}
            (config / "owner.key").write_text("owner-key\n", encoding="utf-8")
            with self.assertRaises(ValueError):
                mcp_json.key(environment)
            (config / "mcp.key").write_text("\n  stored-key \n", encoding="utf-8")
            self.assertEqual(mcp_json.key(environment), "stored-key")
            self.assertEqual(mcp_json.key({**environment, "HISTMERSION_TOKEN": "owner-key"}), "stored-key")
            self.assertEqual(mcp_json.key({**environment, "HISTMERSION_MCP_TOKEN": " env-key "}), "env-key")
            elsewhere = Path(directory) / "elsewhere"
            elsewhere.mkdir()
            (elsewhere / "mcp.key").write_text("other-key\n", encoding="utf-8")
            self.assertEqual(
                mcp_json.key({**environment, "HISTMERSION_CONFIG": str(elsewhere / "histmersion.conf")}),
                "other-key")

    def test_invalid_urls_leave_outputs_untouched(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for url in ["", "file:///x", "localhost:8000", "https://user:pass@example.invalid",
                        "http://example.invalid:bad", "https://example.invalid/?x=1",
                        "https://example.invalid/#x", "http://example.invalid/a\nb",
                        "https://example.invalid/?", "https://example.invalid/#", "https://@example.invalid",
                        "https://example.invalid\\other"]:
                with self.assertRaises(ValueError):
                    mcp_json.write(directory, url, "the-key")
                self.assertEqual(list(root.iterdir()), [])

    def test_symlink_refusal_precedes_any_write(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "other").mkdir()
            (root / "plugin").symlink_to(root / "other", target_is_directory=True)
            with self.assertRaises(ValueError):
                mcp_json.write(directory, "https://example.invalid", "the-key")
            self.assertFalse((root / ".mcp.json").exists())
            self.assertEqual(list((root / "other").iterdir()), [])


class DatabaseTest(unittest.TestCase):
    def setUp(self):
        (ROOT / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(prefix="tooling-", dir=ROOT / "target")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.directory = self.root / "db space"
        self.pg = self.root / "bin"

    def test_only_test_port_and_checkout_target_are_accepted(self):
        self.assertEqual(test_db.location(55473, self.directory), self.directory)
        for port, directory in [(5432, self.directory), (55573, self.directory), (55432, self.directory),
                                (55473, ROOT), (55473, ROOT / "target"), (55473, self.root / "../../../outside")]:
            with self.assertRaises(ValueError), patch.dict(os.environ, {"GITHUB_ACTIONS": ""}):
                test_db.location(port, directory)

    def test_ci_port_is_accepted_only_on_github_actions(self):
        with patch.dict(os.environ, {"GITHUB_ACTIONS": "true"}):
            for directory in [self.root / "runner-temp/test-db", self.directory]:
                self.assertEqual(test_db.location(55432, directory), Path(directory).resolve())
        with patch.dict(os.environ, {"GITHUB_ACTIONS": ""}):
            with self.assertRaises(ValueError):
                test_db.location(55432, self.directory)

    def test_symlinked_paths_are_refused(self):
        (self.root / "link").symlink_to(self.root, target_is_directory=True)
        with self.assertRaises(ValueError):
            test_db.location(55473, self.root / "link/db")

    def test_unowned_existing_directory_is_neither_stopped_nor_deleted(self):
        self.directory.mkdir()
        kept = self.directory / "keep"
        kept.write_text("unchanged")
        with patch.object(subprocess, "run") as called:
            for action in ("up", "down"):
                with self.assertRaises(ValueError):
                    test_db.operate(action, 55473, self.directory, self.pg)
            called.assert_not_called()
        self.assertEqual(kept.read_text(), "unchanged")

    def test_busy_port_does_not_touch_the_existing_service(self):
        with patch.object(test_db.socket, "socket") as socket, patch.object(subprocess, "run") as called:
            socket.return_value.__enter__.return_value.bind.side_effect = OSError("busy")
            with self.assertRaises(OSError):
                test_db.operate("up", 55473, self.directory, self.pg)
            called.assert_not_called()
        self.assertFalse(self.directory.exists())

    def test_lifecycle_and_createdb_failure_cleanup(self):
        for fail in (False, True):
            calls = []
            def command(args, **kwargs):
                calls.append(args)
                if Path(args[0]).name == "createdb" and fail:
                    raise subprocess.CalledProcessError(1, args)
                return subprocess.CompletedProcess(args, 0)
            with patch.object(subprocess, "run", side_effect=command), patch.object(test_db.socket, "socket"):
                if fail:
                    with self.assertRaises(subprocess.CalledProcessError):
                        test_db.operate("up", 55473, self.directory, self.pg)
                else:
                    with contextlib.redirect_stdout(io.StringIO()) as output:
                        test_db.operate("up", 55473, self.directory, self.pg)
                    self.assertIn(":55473/histmersion_test", output.getvalue())
                    test_db.operate("down", 55473, self.directory, self.pg)
            self.assertFalse(self.directory.exists())
            self.assertEqual(calls[-1][-1], "stop")
            self.assertEqual(next(c for c in calls if Path(c[0]).name == "createdb")[-1], "histmersion_test")

    def test_failed_stop_preserves_cluster_and_marker(self):
        self.directory.mkdir()
        (self.directory / test_db.MARKER).write_text("55473")
        def command(args, **kwargs):
            if args[-1] == "stop":
                raise subprocess.CalledProcessError(1, args)
            return subprocess.CompletedProcess(args, 0)
        with patch.object(subprocess, "run", side_effect=command):
            with self.assertRaises(subprocess.CalledProcessError):
                test_db.operate("down", 55473, self.directory, self.pg)
        self.assertTrue((self.directory / test_db.MARKER).exists())

    def test_failed_init_removes_only_the_new_directory(self):
        sibling = self.root / "keep"
        sibling.write_text("keep")
        with patch.object(subprocess, "run", side_effect=subprocess.CalledProcessError(1, ["initdb"])), \
                patch.object(test_db.socket, "socket"):
            with self.assertRaises(subprocess.CalledProcessError):
                test_db.operate("up", 55473, self.directory, self.pg)
        self.assertFalse(self.directory.exists())
        self.assertEqual(sibling.read_text(), "keep")

    def test_unknown_status_prevents_deletion(self):
        self.directory.mkdir()
        (self.directory / test_db.MARKER).write_text("55473")
        with patch.object(subprocess, "run", return_value=subprocess.CompletedProcess([], 4)):
            with self.assertRaises(ValueError):
                test_db.operate("down", 55473, self.directory, self.pg)
        self.assertTrue(self.directory.exists())

    def test_jdbc_guard(self):
        for value in ["jdbc:postgresql://127.0.0.1:55473/fixture_test", "jdbc:postgresql://localhost:55473/histmersion_test"]:
            self.assertEqual(test_run.database_url(value), value)
        for value in ["jdbc:postgresql://127.0.0.1:5432/live", "jdbc:postgresql://127.0.0.1:55573/x_test",
                      "jdbc:postgresql://example.invalid:55473/x_test", "jdbc:postgresql://localhost:55473/live",
                      "jdbc:postgresql://localhost:55473/x_test?host=live", "postgresql://localhost:55473/x_test"]:
            with self.assertRaises(ValueError):
                test_run.database_url(value)


class RunnerTest(unittest.TestCase):
    def test_failed_test_returns_failure_and_stops_its_cluster(self):
        calls = []
        def command(args, **kwargs):
            calls.append((args, kwargs))
            return subprocess.CompletedProcess(args, 9 if args[-1] == "testOnly *" else 0)
        with patch.object(build_parts, "load", return_value=build_parts.parse(GRAPH)), \
                patch.object(subprocess, "run", side_effect=command):
            self.assertEqual(test_run.run("test-it", [], {"PATH": "fixture"}), 9)
        self.assertEqual([c[0][-1] for c in calls], ["up", "testOnly *", "down"])
        self.assertIn(":55473/histmersion_test", calls[1][1]["env"]["HISTMERSION_TEST_DB_URL"])
        self.assertIn("--server", (ROOT / "scripts/dev/sbt.sh").read_text())

    def test_explicit_cluster_is_preserved_and_quick_uses_uncached_tests(self):
        with patch.object(build_parts, "load", return_value=build_parts.parse(GRAPH)), \
                patch.object(subprocess, "run", return_value=subprocess.CompletedProcess([], 0)) as called:
            env = {"PATH": "fixture", "HISTMERSION_TEST_DB_URL": "jdbc:postgresql://localhost:55473/shared_test"}
            self.assertEqual(test_run.run("test-quick", ["model"], env), 0)
        self.assertEqual(called.call_count, 2)
        self.assertEqual(called.call_args_list[0].args[0][-1], "scripts/enforcement/format-check.sh")
        self.assertEqual(called.call_args.args[0][-1], "model/testOnly *")

    def test_unknown_part_is_refused_before_test_or_database_commands(self):
        with patch.object(build_parts, "load", return_value=build_parts.parse(GRAPH)), \
                patch.object(subprocess, "run") as called:
            with self.assertRaises(ValueError):
                test_run.run("test-it", ["server; nativeImage"], {"PATH": "fixture"})
            called.assert_not_called()


class RecipeTest(unittest.TestCase):
    def setUp(self):
        (ROOT / "target").mkdir(exist_ok=True)
        self.temporary = tempfile.TemporaryDirectory(prefix="recipes-", dir=ROOT / "target")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        for name in ["justfile", "scripts/dev/recipes.sh", "scripts/dev/sbt.sh", "scripts/dev/docs.sh", "scripts/dev/mcp_json.py"]:
            destination = self.root / name
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(ROOT / name, destination)

    def just(self, *args, **kwargs):
        return subprocess.run(["just", *args], cwd=self.root, capture_output=True, text=True, **kwargs)

    def test_every_recipe_is_a_single_committed_script_call(self):
        lines = (ROOT / "justfile").read_text().splitlines()
        recipes = [line for line in lines if line.startswith("    ")]
        declarations = [line for line in lines if line and not line.startswith(("set ", " "))]
        self.assertEqual(len(recipes), len(declarations))
        self.assertTrue(all(line.strip().lstrip("@").startswith("bash scripts/dev/recipes.sh ") for line in recipes))

    def test_bundle_preserves_spaces_and_does_not_build_or_execute_binaries(self):
        stage = self.root / "scripts/bundle/stage-native.sh"
        stage.parent.mkdir(parents=True)
        stage.write_text('#!/bin/bash\nset -eu\n[ "$#" = 2 ]\n[ "$1" = "stage name" ]\n[ "$2" = "native dir" ]\n')
        result = self.just("bundle", "stage name", "native dir")
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_mcp_recipe_uses_dotenv_and_space_directory(self):
        destination = self.root / "scratch space"
        destination.mkdir()
        (self.root / ".env").write_text("HISTMERSION_PUBLIC_URL=https://example.invalid/base/\n")
        env = dict(os.environ, HISTMERSION_MCP_TOKEN="recipe-test-key")
        env.pop("HISTMERSION_PUBLIC_URL", None)
        result = self.just("mcp-json", str(destination), env=env)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(json.loads((destination / ".mcp.json").read_text())["mcpServers"]["histmersion"]["url"],
                         "https://example.invalid/base/mcp")

    def test_reference_recipe_forwards_its_arguments_to_the_reference_generator(self):
        producer = self.root / "tools/gen-reference-docs.sh"
        producer.parent.mkdir(parents=True)
        producer.write_text('#!/bin/bash\n[ "$#" = 1 ] && [ "$1" = --check ]\n')
        self.assertEqual(self.just("reference-docs", "--check").returncode, 0)
        self.assertNotEqual(self.just("reference-docs", "--check", "extra").returncode, 0)
        producer.unlink()
        self.assertNotEqual(self.just("reference-docs").returncode, 0)

    def test_sbt_wrapper_uses_checkout_cache_and_preserves_task_arguments(self):
        fake = self.root / "bin/sbt"
        fake.parent.mkdir()
        fake.write_text('#!/bin/bash\nprintf "%s\\n" "$PWD" "$@"\n')
        fake.chmod(0o755)
        env = dict(os.environ, PATH=str(fake.parent) + os.pathsep + os.environ["PATH"])
        result = subprocess.run(["bash", "scripts/dev/sbt.sh", "model/testOnly *; web/testOnly *"],
                                cwd=self.root, env=env, capture_output=True, text=True, check=True)
        self.assertEqual(result.stdout.splitlines(), [str(self.root), "--server", "-batch",
                         f"-Dsbt.global.localcache={self.root}/target/sbt-cache", "model/testOnly *; web/testOnly *"])

    def test_docs_build_is_strict_and_serve_uses_configured_port(self):
        executable = self.root / "docs/.venv/bin/zensical"
        executable.parent.mkdir(parents=True)
        executable.write_text('#!/bin/bash\nprintf "%s\\n" "$PWD" "$@"\n')
        executable.chmod(0o755)
        build = self.just("docs-build")
        self.assertEqual(build.returncode, 0, build.stderr)
        self.assertEqual(build.stdout.splitlines(), [str(self.root / "docs"), "build", "--strict", "--clean"])
        serve = self.just("docs-serve", env=dict(os.environ, HISTMERSION_DOCS_PORT="8123"))
        self.assertEqual(serve.returncode, 0, serve.stderr)
        self.assertEqual(serve.stdout.splitlines(), [str(self.root / "docs"), "serve", "--dev-addr", "localhost:8123"])

    def test_formatter_failure_reaches_the_recipe_caller(self):
        executable = self.root / "bin/scalafmt"
        executable.parent.mkdir()
        executable.write_text('#!/bin/bash\nexit 23\n')
        executable.chmod(0o755)
        result = self.just("fmt", env=dict(os.environ, PATH=str(executable.parent) + os.pathsep + os.environ["PATH"]))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("exit code 23", result.stderr)

    def test_versions_have_one_authoritative_pin(self):
        self.assertRegex((ROOT / "project/build.properties").read_text(), r"^sbt.version=\S+\n$")
        self.assertEqual((ROOT / "project/plugins.sbt").read_text().count('"sbt-kubuszok" %'), 1)
        self.assertNotIn("sbt=", (ROOT / ".sdkmanrc").read_text())


if __name__ == "__main__":
    unittest.main()
