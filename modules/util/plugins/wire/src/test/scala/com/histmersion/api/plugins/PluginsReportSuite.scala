package com.histmersion
package api.plugins

import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.text.Show.shown

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import munit.FunSuite

final class PluginsReportSuite extends FunSuite:
  test("registration states preserve their wire strings and reject unknown states"):
    PluginsReport.State.values.foreach { state =>
      assertEquals(writeToString(state), s"\"${state.wire.shown}\"")
      assertEquals(readFromString[PluginsReport.State](s"\"${state.wire.shown}\""), state)
    }
    intercept[JsonReaderException](readFromString[PluginsReport.State]("\"invented\""))

  test("media contributions retain a distinct public kind"):
    val value = PluginsReport.Provides.contribution(PluginsReport.Kind.Media, PluginsReport.Id("fixture"))
    assertEquals(value.shown, "media-collection:fixture")
    assertEquals(readFromString[PluginsReport.Provides](writeToString(value)), value)

  private def linked: PluginsReport.Installed = PluginsReport.Installed(
    PluginsReport.Digest("0123456789abcdef0123"),
    PluginsReport.SpiVersion(26),
    PluginsReport.Mode.Native,
    Vector(
      PluginsReport
        .Jar(PluginsReport.File("oabooks.jar"), PluginsReport.Sha256("11"), Vector(PluginsReport.Id("oabooks"))),
      PluginsReport.Jar(PluginsReport.File("scadu.jar"), PluginsReport.Sha256("22"), Vector.empty)
    ),
    Vector(PluginsReport.Dependency(PluginsReport.File("xml.jar"), PluginsReport.Sha256("44"))),
    Some(PluginsReport.Kit("0.9.0")),
    None
  )

  test("a linked set round-trips through JSON and names its mode as native or jvm"):
    assertEquals(readFromString[PluginsReport.Installed](writeToString(linked)), linked)
    assertEquals(writeToString(PluginsReport.Mode.Native), "\"native\"")
    assertEquals(writeToString(PluginsReport.Mode.Jvm), "\"jvm\"")

  test("the set is described by its digest, its jars and its mode, or as first-party plugins only"):
    assertEquals(
      PluginsReport.Installed.describe(Some(linked)).shown,
      "0123456789ab… · 2 jars (native): oabooks.jar, scadu.jar"
    )
    assertEquals(
      PluginsReport.Installed
        .describe(
          Some(
            PluginsReport.Installed(
              linked.digest,
              linked.spiVersion,
              PluginsReport.Mode.Jvm,
              linked.jars.take(1),
              Vector.empty,
              None,
              None
            )
          )
        )
        .shown,
      "0123456789ab… · 1 jar (jvm): oabooks.jar"
    )
    assertEquals(PluginsReport.Installed.describe(None).shown, "first-party plugins only (digest e3b0c44298fc…)")
    assertEquals(
      PluginsReport.Installed
        .describe(
          Some(
            PluginsReport.Installed(
              PluginsReport.Installed.emptyDigest,
              linked.spiVersion,
              linked.mode,
              Vector.empty,
              Vector.empty,
              None,
              None
            )
          )
        )
        .shown,
      "first-party plugins only (digest e3b0c44298fc…)"
    )
