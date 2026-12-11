package com.histmersion
package api.plugins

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
