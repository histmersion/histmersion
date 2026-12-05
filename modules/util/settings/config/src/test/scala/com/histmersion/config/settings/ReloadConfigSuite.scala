package com.histmersion.config.settings

import com.histmersion.util.settings.Reload
import hearth.kindlings.sconfigderivation.ConfigDecodingError
import java.time.Duration
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class ReloadConfigSuite extends FunSuite:
  private def read(watch: String, debounce: String): Either[ConfigDecodingError, Reload] =
    ReloadConfig.settings(
      ConfigFactory.parseString(
        s"histmersion { config { watch = $watch, watch-debounce-ms = $debounce, drain-seconds = 10 } }"
      )
    )

  test("histmersion.config reads as the watcher and the drain: off unless watch is on"):
    assertEquals(read(watch = "false", debounce = "500"), Right(Reload(Reload.Watching.Off, Reload.Drain(10L))))
    read(watch = "true", debounce = "500") match
      case Right(Reload(Reload.Watching.On(debounce), drain)) =>
        assertEquals((debounce.period, drain.period), (Duration.ofMillis(500L), Duration.ofSeconds(10L)))
      case other => fail(other.toString)

  test("a debounce of no time is refused under its key"):
    read(watch = "true", debounce = "0") match
      case Left(refused) => assert(refused.getMessage.contains("watch-debounce-ms"), refused.getMessage)
      case Right(read)   => fail(read.toString)
