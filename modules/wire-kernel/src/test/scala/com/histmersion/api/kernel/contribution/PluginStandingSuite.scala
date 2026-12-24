package com.histmersion
package api.kernel.contribution

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import munit.FunSuite

final class PluginStandingSuite extends FunSuite:
  test("a standing notes the plugin beside an id, or that no installed plugin has it"):
    assertEquals(PluginStanding.Installed(PluginStanding.Plugin("oa-unpaywall")).note, " (oa-unpaywall)")
    assertEquals(PluginStanding.Known(PluginStanding.Plugin("oa-unpaywall")).note, " (oa-unpaywall, not loaded)")
    assertEquals(PluginStanding.NotInstalled.note, " (not installed)")

  test("every standing round-trips through its JSON"):
    Vector(
      PluginStanding.Installed(PluginStanding.Plugin("oabooks")),
      PluginStanding.Known(PluginStanding.Plugin("pmc")),
      PluginStanding.NotInstalled
    ).foreach(standing => assertEquals(readFromString[PluginStanding](writeToString(standing)), standing))
