package com.histmersion
package server

import munit.FunSuite

import scala.concurrent.duration.Duration

final class CatalogueBundleReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  test("home corrects the imported catalogue event through the recorded request"):
    FrozenImportReplay.corrected(request = 537, heading = "== home: imported event corrected")

  test("the separate empty catalogue import reproduces all auxiliary rows"):
    FrozenImportReplay.replay(
      suite = "CatalogueOracleSuite",
      answer = "catalogue/data.txt",
      instance = "cat",
      imports = Vector(448),
      headings = Map(448 -> "# imported into an empty collection"),
      rowHeadings = Map(448 -> "# imported into an empty collection"),
      columns = CatalogueReplaySuite.tables.map(_ -> "*") :+ ("place_overrides" -> "*"),
      normalized = CatalogueReplaySuite.row,
      labels = Vector(454),
      after = Map(448 -> Vector(455))
    )

  test("catalogue since imports reproduce the copy's rows"):
    FrozenImportReplay.replay(
      suite = "CatalogueOracleSuite",
      answer = "catalogue/exchange.txt",
      instance = "xcat",
      imports = Vector(535, 573),
      headings = Map(573 -> "# the changes since the shared history imported into a copy"),
      rowHeadings = Map(573 -> "# the copy's rows"),
      columns = CatalogueReplaySuite.tables.map(_ -> "*"),
      normalized = CatalogueReplaySuite.row,
      omissions = Map(573 -> Map("zz_well" -> "place:zz_hill"))
    )
