package com.histmersion
package server

import api.settings.instance.About
import kernel.boundary.config.NewtypeConfig.given

import munit.FunSuite

final class BuildStampReadSuite extends FunSuite:
  private val stamp =
    "commit=\"0123456789abcdef0123456789abcdef01234567\"\ndate=\"2026-12-30T18:00:00+01:00\"\n"

  private def commit(properties: String): Option[About.Build.Commit] =
    Serving.Bundled.stamped[About.Build.Commit](properties = properties, key = "commit")

  test("the build stamp names the commit About shows, and its date"):
    assertEquals(commit(stamp), Some(About.Build.Commit("0123456789abcdef0123456789abcdef01234567")))
    assertEquals(
      Serving.Bundled.stamped[About.Build.Date](properties = stamp, key = "date"),
      Some(About.Build.Date("2026-12-30T18:00:00+01:00"))
    )

  test("a stamp written without a checkout, or an unreadable one, names nothing"):
    assertEquals(commit(""), None)
    assertEquals(commit("date=\"x\"\n"), None)
    assertEquals(commit("commit=\"unterminated\n"), None)

  test("the server answers unknown when the class path carries no stamp"):
    val bundled = Serving.Bundled.read(getClass.getClassLoader)
    assertEquals(bundled.commit, None)
    assertEquals(bundled.commitDate, None)
