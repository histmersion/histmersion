package com.histmersion
package util.settings

import util.nonempty.NonEmptyVector

import munit.FunSuite

final class SettingReachSuite extends FunSuite:
  private def reach(key: Setting.Key): Setting.Reach = key.reach

  test("settings that run programs, open the network, hold secrets or decide who is let in are administrative"):
    Vector(
      Setting.Key("histmersion.agents.providers.claude-code.command"),
      Setting.Key("histmersion.agents.providers.claude-code.extra-args"),
      Setting.Key("histmersion.agents.providers.codex.home"),
      Setting.Key("histmersion.agents.providers.openai.base-url"),
      Setting.Key("histmersion.agents.providers.anthropic.api-key"),
      Setting.Key("histmersion.agents.runtimes.plugin-author"),
      Setting.Key("histmersion.agents.system-roles.autopilot.permissions"),
      Setting.Key("histmersion.auth.trusted-networks"),
      Setting.Key("histmersion.auth"),
      Setting.Key("histmersion.people.roles.anonymous"),
      Setting.Key("histmersion.server.host"),
      Setting.Key("histmersion.server.public-url"),
      Setting.Key("histmersion.db.password"),
      Setting.Key("histmersion.plugins.ai-openai.api-key"),
      Setting.Key("histmersion.plugins.order"),
      Setting.Key("histmersion.plugin-host.tools.calibredb.time"),
      Setting.Key("histmersion.backups.pg-bin-dir"),
      Setting.Key("histmersion.cli.curl")
    ).foreach(key => assertEquals(key -> reach(key), key -> Setting.Reach.Administrative))

  test("research preferences and limits are ordinary"):
    Vector(
      Setting.Key("histmersion.server.port"),
      Setting.Key("histmersion.limits.max-page"),
      Setting.Key("histmersion.agents.enabled"),
      Setting.Key("histmersion.ui.default-zoom"),
      Setting.Key("histmersion.acquire.recheck.per-day"),
      Setting.Key("histmersion.serverless.host")
    ).foreach(key => assertEquals(key -> reach(key), key -> Setting.Reach.Ordinary))

  test("a value that holds a URL with a password is shown with the password masked, nothing else changed"):
    assertEquals(
      Setting.Value("jdbc:postgresql://histmersion:s3cr$t@localhost:5432/histmersion").redacted,
      Setting.Value("jdbc:postgresql://histmersion:***@localhost:5432/histmersion")
    )
    assertEquals(
      Setting.Value("[\"https://a:b@one.example/x\", \"https://two.example/y\"]").redacted,
      Setting.Value("[\"https://a:***@one.example/x\", \"https://two.example/y\"]")
    )
    assertEquals(Setting.Value("https://user@one.example/").redacted, Setting.Value("https://user@one.example/"))
    assertEquals(Setting.Value("plain text: a@b").redacted, Setting.Value("plain text: a@b"))

  test("a write is administrative when any of its edits is, and its ordinary view names each such key"):
    val write = Write(
      NonEmptyVector.of(
        Write.Edit.Unset(Setting.Key("histmersion.server.port")),
        Write.Edit.Set(Setting.Key("histmersion.auth.api-key"), Write.Typed("x")),
        Write.Edit.Unset(Setting.Key("histmersion.auth.api-key"))
      ),
      expected = None,
      consent = Write.Consent.Withheld
    )
    assertEquals(write.reach, Setting.Reach.Administrative)
    assertEquals(
      write.ordinary.left.map(_.toVector),
      Left(Vector(Write.Problem.Administrative(Setting.Key("histmersion.auth.api-key"))))
    )
    val plain = Write(
      NonEmptyVector.one(Write.Edit.Unset(Setting.Key("histmersion.server.port"))),
      expected = None,
      consent = Write.Consent.Withheld
    )
    assertEquals(plain.reach, Setting.Reach.Ordinary)
    assertEquals(plain.ordinary, Right(plain))
