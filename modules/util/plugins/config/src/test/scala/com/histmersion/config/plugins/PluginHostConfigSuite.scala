package com.histmersion.config.plugins

import java.time.Duration
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class PluginHostConfigSuite extends FunSuite:
  test("a plugin call's time budget is read in seconds; zero is refused"):
    def read(seconds: Int) =
      PluginHostConfig.settings(ConfigFactory.parseString(s"histmersion.plugin-host.call-seconds = $seconds"))
    assertEquals(read(120).map(_.callSeconds.period), Right(Duration.ofSeconds(120L)))
    assert(read(0).isLeft)
