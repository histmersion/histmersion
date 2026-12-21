package com.histmersion
package server

import munit.FunSuite

import scala.concurrent.duration.Duration

final class ResearchBundleReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")
  test("research whole and since imports reproduce retained versions and derived links"):
    FrozenImportReplay.replay(
      suite = "ResearchOracleSuite",
      answer = "research/exchange.txt",
      instance = "lib",
      imports = Vector(9, 21, 10, 22),
      headings = Map(
        9 -> "# home and inc imported lib",
        10 -> "# home and inc imported lib",
        21 -> "# the whole bundle imported into an empty collection",
        22 -> "# the part since imported into inc"
      ),
      rowHeadings =
        Map(21 -> "# the whole bundle imported into an empty collection", 22 -> "# the part since imported into inc"),
      columns = ResearchApplyReplaySuite.tables,
      labels = Vector(19)
    )
