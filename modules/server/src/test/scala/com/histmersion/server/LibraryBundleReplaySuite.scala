package com.histmersion
package server

import munit.FunSuite

import scala.concurrent.duration.Duration

final class LibraryBundleReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")
  test("library whole and since imports reproduce the frozen requests and rows"):
    FrozenImportReplay.replay(
      suite = "LibraryOracleSuite",
      answer = "library/exchange.txt",
      instance = "lib",
      imports = Vector(6, 21, 7, 22),
      headings = Map(
        6 -> "# home and inc imported lib",
        7 -> "# home and inc imported lib",
        21 -> "# the whole bundle imported into an empty collection",
        22 -> "# the part since imported into inc"
      ),
      rowHeadings =
        Map(21 -> "# the whole bundle imported into an empty collection", 22 -> "# the part since imported into inc"),
      columns = FrozenImportReplay.library
    )
