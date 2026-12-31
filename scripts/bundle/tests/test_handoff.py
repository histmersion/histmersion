import json
import os
from pathlib import Path
import plistlib
import shutil
import stat
import sys
import tempfile
import unittest
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import handoff


FIXTURES = Path(__file__).resolve().parent / "fixtures" / "handoff"
REFERENCE = """histmersion {
  agents {
    enabled = false
    enabled = ${?HISTMERSION_AGENTS_ENABLED}
    providers.claude-code.command = "claude"
    providers.claude-code.command = ${?HISTMERSION_AGENTS_CLAUDE_COMMAND}
  }
  corpus.dir = ""
  corpus.dir = ${?HISTMERSION_CORPUS_DIR}
  plugin-host {
    call-seconds = 120
  }
}
"""
DEFAULTS = {
    "oa-core": "enabled = true\nenabled = ${?HISTMERSION_PLUGIN_OA_CORE_ENABLED}\napi-key = null\n",
    "oa-landing": "enabled = true\n",
    "oa-openalex": "enabled = true\n",
    "oa-unpaywall": "enabled = true\ncontact-email = null\n",
}


def fake_kit(root, reference=REFERENCE):
    lib = root / "kit" / "lib"
    lib.mkdir(parents=True)
    with zipfile.ZipFile(lib / "util-settings-config.jar", "w") as archive:
        archive.writestr("reference.conf", reference)
    with zipfile.ZipFile(lib / "plugins-fetchers.jar", "w") as archive:
        for plugin, text in DEFAULTS.items():
            archive.writestr(f"META-INF/histmersion/plugins/{plugin}.conf", text)
    return root / "kit"


class ReadingTest(unittest.TestCase):
    def test_comments_end_code_only_outside_quotes(self):
        self.assertEqual(handoff.code_part('a = "x#y" # note'), 'a = "x#y" ')
        self.assertEqual(handoff.code_part('url = "http://h/p" // note'), 'url = "http://h/p" ')
        self.assertEqual(handoff.code_part("# whole line"), "")

    def test_paths_follow_blocks_and_dotted_keys(self):
        text = 'histmersion {\n  plugins {\n    oa-core.api-key = "x"\n    hello {\n      on = true\n    }\n  }\n}\n' \
               'histmersion.acquire.chain = "a,b"\n'
        sets = [(row["path"], row["value"]) for row in handoff.structure(text) if row["kind"] == "set"]
        self.assertEqual(sets, [(["histmersion", "plugins", "oa-core", "api-key"], '"x"'),
                                (["histmersion", "plugins", "hello", "on"], "true"),
                                (["histmersion", "acquire", "chain"], '"a,b"')])

    def test_declared_variables_and_keys(self):
        self.assertEqual(handoff.declared_variables([REFERENCE]),
                         {"HISTMERSION_AGENTS_ENABLED", "HISTMERSION_AGENTS_CLAUDE_COMMAND", "HISTMERSION_CORPUS_DIR"})
        self.assertEqual(handoff.top_level_keys(DEFAULTS["oa-unpaywall"]), ["contact-email", "enabled"])
        self.assertTrue(handoff.declares([REFERENCE], ["histmersion", "plugin-host", "call-seconds"]))
        self.assertFalse(handoff.declares([REFERENCE], handoff.SECRET_VARIABLES.split(".")))


class SecretsTest(unittest.TestCase):
    def test_names_outside_the_plugin_prefix_are_renamed_in_code_only(self):
        text = ('a = "env:HISTMERSION_CORE_KEY"\nb = "env:HISTMERSION_PLUGIN_SECRET_OK"\nc = "env:own_name"\n'
                '# d = "env:HISTMERSION_CORE_KEY"\n')
        rewritten, renames, listed = handoff.rewrite_secrets(text, "rename", False)
        self.assertEqual(renames, {"HISTMERSION_CORE_KEY": "HISTMERSION_PLUGIN_SECRET_CORE_KEY",
                                   "own_name": "HISTMERSION_PLUGIN_SECRET_OWN_NAME"})
        self.assertEqual(listed, [])
        self.assertEqual(rewritten.splitlines(), [
            'a = "env:HISTMERSION_PLUGIN_SECRET_CORE_KEY"', 'b = "env:HISTMERSION_PLUGIN_SECRET_OK"',
            'c = "env:HISTMERSION_PLUGIN_SECRET_OWN_NAME"', '# d = "env:HISTMERSION_CORE_KEY"'])

    def test_listing_needs_the_candidates_setting(self):
        text = 'a = "env:HISTMERSION_CORE_KEY"\n'
        with self.assertRaises(handoff.Refused):
            handoff.rewrite_secrets(text, "list", False)
        rewritten, renames, listed = handoff.rewrite_secrets(text, "list", True)
        self.assertEqual((renames, listed), ({}, ["HISTMERSION_CORE_KEY"]))
        self.assertTrue(rewritten.endswith(f'{handoff.SECRET_VARIABLES} = ["HISTMERSION_CORE_KEY"]\n'))

    def test_two_names_for_one_secret_are_refused(self):
        with self.assertRaises(handoff.Refused):
            handoff.rewrite_secrets('a = "env:HISTMERSION_X"\nb = "env:X"\n', "rename", False)


class OaIndexTest(unittest.TestCase):
    def setUp(self):
        self.keys = handoff.successor_keys(DEFAULTS)

    def test_the_fixtures_block_order_and_comment(self):
        text = (FIXTURES / "histmersion.conf").read_text()
        rewritten, notes = handoff.rewrite_oa_index(text, self.keys)
        self.assertIn("    order = [oabooks, oa-unpaywall, oa-core, oa-openalex, oa-landing, scadu]", rewritten)
        self.assertIn("    oa-index {\n      batch-size = 20\n    }", rewritten)
        self.assertNotIn("contact-email = \"someone@example.org\"\n    }", rewritten)
        self.assertIn("# histmersion.plugins.oa-index.enabled = true", rewritten)
        tail = rewritten.splitlines()[-5:]
        self.assertEqual(tail, [f"histmersion.plugins.{p}.enabled = false" for p in handoff.OA_SUCCESSORS]
                         + ['histmersion.plugins.oa-unpaywall.contact-email = "someone@example.org"'])
        self.assertTrue(any("batch-size" in note and "left in place" in note for note in notes))

    def test_a_block_of_carried_keys_goes_entirely_and_set_successors_win(self):
        text = ("histmersion.plugins {\n  oa-core.enabled = true\n  oa-index {\n    enabled = false\n  }\n}\n")
        rewritten, notes = handoff.rewrite_oa_index(text, self.keys)
        self.assertNotIn("oa-index", rewritten)
        self.assertNotIn("histmersion.plugins.oa-core.enabled = false", rewritten)
        self.assertIn("histmersion.plugins.oa-landing.enabled = false", rewritten)
        self.assertTrue(any("is set already" in note for note in notes))

    def test_successors_already_ordered_are_not_repeated(self):
        text = "histmersion.plugins.order = [oa-core, oa-index]\n"
        rewritten, _ = handoff.rewrite_oa_index(text, self.keys)
        self.assertEqual(rewritten, "histmersion.plugins.order = [oa-core, oa-unpaywall, oa-openalex, oa-landing]\n")

    def test_a_form_it_cannot_rewrite_is_named(self):
        text = "histmersion.plugins { oa-index { enabled = false } }\n"
        rewritten, notes = handoff.rewrite_oa_index(text, self.keys)
        self.assertEqual(rewritten, text)
        self.assertTrue(any("edit it by hand" in note for note in notes))

    def test_a_file_without_the_former_plugin_is_unchanged(self):
        text = "histmersion {\n  backups.keep = 2\n}\n"
        self.assertEqual(handoff.rewrite_oa_index(text, self.keys), (text, []))


class EnvironmentTest(unittest.TestCase):
    def test_moves_keeps_carries_and_names_unread_variables(self):
        environment = {"HISTMERSION_CORE_KEY": "k", "HISTMERSION_CORPUS_DIR": "/c", "OWN": "v",
                       "HISTMERSION_PLUGIN_OA_INDEX_ENABLED": "false", "HISTMERSION_GONE": "1", "PATH": "/bin"}
        declared = {"HISTMERSION_CORPUS_DIR"}
        renames = {"HISTMERSION_CORE_KEY": "HISTMERSION_PLUGIN_SECRET_CORE_KEY",
                   "HISTMERSION_CORPUS_DIR": "HISTMERSION_PLUGIN_SECRET_CORPUS_DIR",
                   "MISSING": "HISTMERSION_PLUGIN_SECRET_MISSING"}
        planned, notes = handoff.environment_plan(environment, declared, renames, ["oa-core", "oa-landing"])
        self.assertNotIn("HISTMERSION_CORE_KEY", planned)
        self.assertEqual(planned["HISTMERSION_PLUGIN_SECRET_CORE_KEY"], "k")
        self.assertEqual(planned["HISTMERSION_CORPUS_DIR"], "/c")
        self.assertEqual(planned["HISTMERSION_PLUGIN_SECRET_CORPUS_DIR"], "/c")
        self.assertEqual(planned["HISTMERSION_PLUGIN_OA_CORE_ENABLED"], "false")
        self.assertEqual(planned["PATH"], "/bin")
        joined = "\n".join(notes)
        self.assertIn("MISSING: named by a plugin secret reference, but the service does not set it", joined)
        self.assertIn("HISTMERSION_GONE: no setting of the candidate reads it", joined)
        self.assertNotIn("k\n", joined)


class InventoryTest(unittest.TestCase):
    def test_archives_are_listed_with_whether_the_candidate_can_name_them(self):
        with tempfile.TemporaryDirectory() as temporary:
            data = Path(temporary)
            (data / "backups").mkdir()
            (data / "bundles").mkdir()
            (data / "backups" / "histmersion-20261222T020000Z.dump").write_bytes(b"x" * 10)
            (data / "backups" / "pinned-histmersion-20261222T020000Z.dump").write_bytes(b"x")
            (data / "backups" / "odd name.dump").write_bytes(b"x")
            (data / "bundles" / "export.hmx").write_bytes(b"x")
            found = {entry["file"]: entry["listed by the candidate"] for entry in handoff.backups_inventory(data)}
            self.assertEqual(found, {"histmersion-20261222T020000Z.dump": True,
                                     "pinned-histmersion-20261222T020000Z.dump": True, "odd name.dump": False,
                                     "export.hmx": True})

    def test_the_output_never_overlaps_the_live_installation_and_is_fresh(self):
        home = Path("/Users/someone")
        for path in ("/Users/someone/.config/histmersion/plan", "/Users/someone/Applications",
                     "/Users/someone/Library/Application Support/Histmersion/x"):
            with self.assertRaises(handoff.Refused, msg=path):
                handoff.fresh_output(Path(path), home)
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaises(handoff.Refused):
                handoff.fresh_output(Path(temporary), home)

    def test_the_copied_project_reads_the_candidates_repository_only(self):
        with tempfile.TemporaryDirectory() as temporary:
            project = Path(temporary) / "project.scala"
            project.write_text("//> using scala 3.10.2\n//> using repository m2Local\n")
            handoff.isolated_project(project, Path(temporary) / "m2")
            self.assertEqual(project.read_text().splitlines()[1],
                             "//> using repository " + (Path(temporary) / "m2").as_uri())
            with self.assertRaises(handoff.Refused):
                handoff.isolated_project(project, Path(temporary) / "m2")


class PlanAndApplyTest(unittest.TestCase):
    def test_a_dry_run_writes_only_its_output_and_apply_keeps_backups(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            kit = fake_kit(root)
            config = root / "live" / "histmersion.conf"
            config.parent.mkdir()
            shutil.copyfile(FIXTURES / "histmersion.conf", config)
            plist = root / "live" / "service.plist"
            shutil.copyfile(FIXTURES / "service.plist", plist)
            before = {path.name: path.read_bytes() for path in (config, plist)}
            record = handoff.plan(config, plist, kit, None, [], root / "out", "rename", Path("/Users/someone"))
            self.assertEqual({path.name: path.read_bytes() for path in (config, plist)}, before)
            self.assertEqual(sorted(path.name for path in (root / "out").iterdir()),
                             ["environment.json", "histmersion.conf", "plan.json"])
            self.assertEqual(stat.S_IMODE((root / "out" / "environment.json").stat().st_mode), 0o600)
            text = handoff.report(record)
            self.assertNotIn("fixture-core-key-not-a-secret", text)
            self.assertNotIn("fixture-core-key-not-a-secret", (root / "out" / "plan.json").read_text())
            self.assertEqual(record["secrets"]["renamed"]["HISTMERSION_CORE_KEY"], "HISTMERSION_PLUGIN_SECRET_CORE_KEY")
            planned = json.loads((root / "out" / "environment.json").read_text())
            self.assertEqual(planned["HISTMERSION_PLUGIN_SECRET_CORE_KEY"], "fixture-core-key-not-a-secret")
            self.assertEqual(planned["HISTMERSION_AGENTS_ENABLED"], "true")
            self.assertTrue(any("HISTMERSION_RETIRED_SETTING" in note for note in record["environment"]["notes"]))

            backup = handoff.apply(root / "out", config, plist, Path("/Users/someone"))
            self.assertEqual(backup.read_bytes(), before["histmersion.conf"])
            self.assertEqual(config.read_text(), (root / "out" / "histmersion.conf").read_text())
            with open(plist, "rb") as source:
                document = plistlib.load(source)
            self.assertEqual(document["Label"], "com.histmersion.test.handoff")
            self.assertEqual(document["EnvironmentVariables"], planned)
            self.assertTrue(any(path.name.startswith("service.plist.before-next-") for path in plist.parent.iterdir()))
            with self.assertRaises(handoff.Refused):
                handoff.apply(root / "out", config, plist, Path("/Users/someone"))

    def test_the_candidates_inventory_names_grants_and_the_digest_awaiting_approval(self):
        digest = "e13818c8" + "0" * 56
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            server = root / "bundle" / "bin" / "histmersion-server"
            server.parent.mkdir(parents=True)
            server.write_text("#!/bin/sh\n[ \"$1\" = --plugins ] || exit 1\n"
                              "if grep -q oabooks \"$HISTMERSION_CONFIG\"; then state=registered; detail=; else "
                              f"state=failed; detail='Unapproved(oabooks,{digest})'; fi\n"
                              "printf 'plugin\\toabooks\\t0.5.0\\t26\\t%s\\t%s\\n' \"$state\" \"$detail\" > \"$2\"\n"
                              "printf 'grant\\toabooks\\thosts\\topenlibrary.org,archive.org\\n' >> \"$2\"\n"
                              "printf 'bundled\\t31\\nspi\\t26\\n' >> \"$2\"\n")
            server.chmod(0o755)
            plan = root / "plan"
            plan.mkdir()
            (plan / "plan.json").write_text("{}\n")
            config = plan / "histmersion.conf"
            config.write_text('histmersion.ui.title = "owner"\n')
            (root / "out").mkdir()
            code, plugins = handoff.inventory(root / "bundle", root / "data", config, root / "out", None, root,
                                              "grants")
            self.assertEqual(code, 0)
            self.assertEqual(plugins["oabooks"]["awaiting"], digest)
            self.assertEqual(plugins["oabooks"]["grants"], {"hosts": ["openlibrary.org", "archive.org"]})
            self.assertEqual(handoff.awaiting(plugins)["oabooks"],
                             {"digest": digest, "grants": "hosts openlibrary.org, archive.org"})
            with self.assertRaisesRegex(handoff.Refused, "not .* given"):
                handoff.approve_in_plan(config, {"oabooks": "f" * 64}, plugins)
            with self.assertRaisesRegex(handoff.Refused, "no grants awaiting"):
                handoff.approve_in_plan(config, {"scadu": digest}, plugins)
            handoff.approve_in_plan(config, {"oabooks": digest}, plugins)
            handoff.approve_in_plan(config, {"oabooks": digest}, plugins)
            self.assertEqual(config.read_text(), 'histmersion.ui.title = "owner"\n'
                             f'histmersion.plugin-host.approved-grants."oabooks" = "{digest}"\n')
            _, after = handoff.inventory(root / "bundle", root / "data", config, root / "out", None, root,
                                         "grants-approved")
            self.assertEqual(after["oabooks"]["state"], "registered")
            self.assertIsNone(after["oabooks"]["awaiting"])

    def test_approvals_go_only_into_a_plan_and_name_a_digest(self):
        with tempfile.TemporaryDirectory() as temporary:
            config = Path(temporary) / "histmersion.conf"
            config.write_text("")
            with self.assertRaisesRegex(handoff.Refused, "not a planned settings file"):
                handoff.approve_in_plan(config, {"oabooks": "0" * 64}, {"oabooks": {"awaiting": "0" * 64}})
            with self.assertRaisesRegex(handoff.Refused, "not a planned settings file"):
                handoff.rebuild_plugins(Path(temporary), [], Path(temporary) / "out", None, config,
                                        Path("/Users/someone"), approve=["oabooks=" + "0" * 64])
            self.assertEqual(config.read_text(), "")
        for given in ("oabooks", "oabooks=abc", "Oabooks=" + "0" * 64, "=" + "0" * 64):
            with self.subTest(given=given), self.assertRaises(handoff.Refused):
                handoff.approvals([given])
        self.assertEqual(handoff.approvals(["scadu=" + "a" * 64]), {"scadu": "a" * 64})

    def test_rebuilding_plugins_needs_a_jdk_and_writes_nothing_without_one(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            config = root / "histmersion.conf"
            config.write_text("")
            for java_home in (None, root / "no-jdk"):
                with self.subTest(java_home=java_home), self.assertRaisesRegex(handoff.Refused, "--java-home"):
                    handoff.rebuild_plugins(root, [], root / "out", java_home, config, Path("/Users/someone"))
            self.assertFalse((root / "out").exists())

    def test_the_tailnet_names_and_page_origins_carry_over_and_a_trusted_tailnet_is_flagged(self):
        text = """histmersion {
  server.public-url = "https://macbook-chili-piper.taila0b104.ts.net:8443"
  auth {
    hosts = [
      "macbook-chili-piper.taila0b104.ts.net",
      "cp-m4.mjk-empire"
    ]
    trusted-networks = ["127.0.0.0/8", "::1/128", "100.64.0.0/10", "fd7a:115c:a1e0::/48"]
    proxy-networks = ["127.0.0.0/8", "::1/128"]
  }
}
"""
        planned = handoff.access_plan(text, {})
        self.assertEqual(planned["lines"], [
            'histmersion.auth.origins += "https://macbook-chili-piper.taila0b104.ts.net:8443"',
            'histmersion.auth.origins += "https://cp-m4.mjk-empire:8443"',
        ])
        self.assertEqual(len(planned["flags"]), 1)
        self.assertIn("100.64.0.0/10, fd7a:115c:a1e0::/48", planned["flags"][0])
        self.assertIn("authenticated-networks", planned["flags"][0])
        moved = handoff.access_plan(text.replace('"cp-m4.mjk-empire"', '"cp-m4.mjk-empire"\n    ]\n    origins = [\n'
                                                 '      "https://cp-m4.mjk-empire:8443"'),
                                    {"HISTMERSION_PUBLIC_URL": "https://cp-m4.mjk-empire:8443"})
        self.assertEqual(moved["lines"], ['histmersion.auth.origins += "https://macbook-chili-piper.taila0b104.ts.net:8443"'])
        bare = handoff.access_plan('histmersion.server.public-url = "http://studio.example:8000"\n', {})
        self.assertEqual(bare["lines"], ['histmersion.auth.hosts += "studio.example"',
                                         'histmersion.auth.origins += "http://studio.example:8000"'])
        self.assertEqual(bare["flags"], [])
        self.assertEqual(handoff.access_plan('histmersion.server.public-url = "http://localhost:8000"\n', {})["lines"],
                         [])

    def test_a_kit_without_settings_is_refused(self):
        with tempfile.TemporaryDirectory() as temporary:
            (Path(temporary) / "lib").mkdir()
            with self.assertRaises(handoff.Refused):
                handoff.kit_resources(Path(temporary))


if __name__ == "__main__":
    unittest.main()
