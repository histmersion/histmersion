package com.histmersion
package server

import munit.FunSuite

import scala.concurrent.duration.Duration

final class CatalogueBundleReplaySuite extends FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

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
