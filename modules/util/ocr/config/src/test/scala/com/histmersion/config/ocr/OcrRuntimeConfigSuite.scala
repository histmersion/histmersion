package com.histmersion.config.ocr

import com.histmersion.util.http.Url
import com.histmersion.util.process.{Argument, Run}
import com.histmersion.util.storage.Root
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class OcrRuntimeConfigSuite extends FunSuite:
  private def settings(text: String): OcrRuntimeConfig = OcrRuntimeConfig
    .settings(
      ConfigFactory
        .parseString(text)
        .withFallback(ConfigFactory.parseString("""
      histmersion.runtime {
        enabled = false
        home = ""
        data-dir = ""
        converter-port = 8100
      }
    """))
        .resolve()
    )
    .getOrElse(fail("no runtime settings"))

  test("standalone mode keeps the external converter and enables no supervision"):
    assertEquals(settings("").runtime(fallbackHome = Root("/bundle"), fallbackData = Root("/data")), None)

  test("enabled runtime uses fallback paths, loopback and master's shutdown grace"):
    val runtime = settings("histmersion.runtime.enabled = true")
      .runtime(fallbackHome = Root("/bundle"), fallbackData = Root("/data"))
      .getOrElse(fail("no runtime"))
    assertEquals(runtime.home, Root("/bundle"))
    assertEquals(runtime.data, Root("/data"))
    assertEquals(runtime.url, Url("http://127.0.0.1:8100"))
    assertEquals(runtime.port, Argument("8100"))
    assertEquals(runtime.grace, Run.Grace(10000L))

  test("a detected bundle activates supervision while explicit paths and port win"):
    val runtime = settings("""
      histmersion.runtime {
        home = "/chosen"
        data-dir = "/chosen-data"
        converter-port = 18173
      }
    """)
      .runtime(
        fallbackHome = Root("/fallback"),
        fallbackData = Root("/fallback-data"),
        detected = Some(Root("/detected"))
      )
      .getOrElse(fail("no detected runtime"))
    assertEquals(runtime.home, Root("/chosen"))
    assertEquals(runtime.data, Root("/chosen-data"))
    assertEquals(runtime.url, Url("http://127.0.0.1:18173"))
