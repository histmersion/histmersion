package com.histmersion.config.plugins

import java.time.Duration
import com.histmersion.util.process.{Run, Tool}
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class PluginHostConfigSuite extends FunSuite:
  test("a plugin call's time budget is read in seconds; zero is refused"):
    def read(seconds: Int) =
      PluginHostConfig.settings(ConfigFactory.parseString(s"histmersion.plugin-host.call-seconds = $seconds"))
    assertEquals(read(120).map(_.callSeconds.period), Right(Duration.ofSeconds(120L)))
    assert(read(0).isLeft)
    assertEquals(read(120).map(_.bounds), Right(Map.empty))

  test("host tool bounds are typed, fixed to Calibre tools and refuse non-positive limits"):
    def read(output: Int) = PluginHostConfig.settings(ConfigFactory.parseString(s"""histmersion.plugin-host {
      |call-seconds = 120
      |tools {
      |calibredb { time = 20000, output = $output, grace = 250 }
      |sqlite3 { time = 10000, output = $output, grace = 250 }
      |arbitrary { time = 10000, output = $output, grace = 250 }
      |}
      |}""".stripMargin))
    assertEquals(
      read(1024).map(_.bounds),
      Right(
        Map(
          Tool("calibredb") -> Run.Limits(Run.Time(20000L), Run.Output(1024), Run.Grace(250L)),
          Tool("sqlite3") -> Run.Limits(Run.Time(10000L), Run.Output(1024), Run.Grace(250L))
        )
      )
    )
    assert(read(0).isLeft)
