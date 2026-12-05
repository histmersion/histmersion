package com.histmersion.server

import com.histmersion.config.plugins.PluginHostConfig
import com.histmersion.util.http.{Http, HttpProblem}
import com.histmersion.util.nonempty.NonEmptyVector
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class PluginBootSuite extends FunSuite:
  test("the server's first plugin generation is built from its settings; none on the class path is no failure"):
    val clock = Clock.fixed(Instant.parse("2026-12-05T12:00:00Z"), ZoneOffset.UTC)
    val resolved = ConfigFactory.parseString("histmersion.plugin-host.call-seconds = 5, histmersion.plugins.order = []")
    val read = PluginHostConfig.settings(resolved)
    assert(read.isRight, read.toString)
    read.foreach { settings =>
      val offline = Http.scripted(request => Left(NonEmptyVector.one(HttpProblem.Malformed(request.url))))
      val set = PluginBoot(getClass.getClassLoader, settings, clock).generation(resolved, Map.empty)(using offline)
      assertEquals(set.plugins, Vector.empty)
      assertEquals(set.notes, Vector.empty)
    }
