package com.histmersion
package config.automation

import domain.automation.models.CodexRetention
import util.process.{Run, Tool}

import hearth.kindlings.sconfigderivation.ConfigDecodingError
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class CodexRetentionConfigSuite extends FunSuite:
  private def read(vacuum: String, seconds: String): Either[ConfigDecodingError, CodexRetention] =
    CodexRetentionConfig.settings(
      ConfigFactory.parseString(
        s"""histmersion {
           |  agents.providers.codex {
           |    command = "codex", home = "", keep-sessions-days = 14, vacuum = $vacuum,
           |    retention-every-hours = 24, sqlite = "sqlite3", vacuum-seconds = $seconds
           |  }
           |  plugin-host.tools.sqlite3 { time = 10000, output = 16777216, grace = 250 }
           |}""".stripMargin
      )
    )

  test("the Codex home's retention reads its block and takes sqlite3's output and stop bounds from the host's"):
    assertEquals(
      read(vacuum = "true", seconds = "600"),
      Right(
        CodexRetention(
          CodexRetention.Days(14),
          CodexRetention.Vacuum.On,
          CodexRetention.Hours(24),
          Tool("sqlite3"),
          Run.Limits(Run.Time(600000L), Run.Output(16777216), Run.Grace(250L))
        )
      )
    )
    assertEquals(read(vacuum = "false", seconds = "600").map(_.vacuum), Right(CodexRetention.Vacuum.Off))

  test("a vacuum with no time to run is refused"):
    assert(read(vacuum = "true", seconds = "0").isLeft)
