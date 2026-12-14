package com.histmersion
package domain.catalogue.gazetteer

import munit.FunSuite

final class PointAreaKindsSuite extends FunSuite:
  test("configured kinds retain custom words and normalize case, whitespace and duplicates"):
    assertEquals(
      Gazetteer.PointAreaKinds.listed(Gazetteer.PointAreaKinds(" Region, POLITY , region, , Custom ")),
      Set(Gazetteer.PointAreaKinds("region"), Gazetteer.PointAreaKinds("polity"), Gazetteer.PointAreaKinds("custom"))
    )

  test("an empty configured set disables point-area pruning"):
    assertEquals(Gazetteer.PointAreaKinds.listed(Gazetteer.PointAreaKinds(" , ")), Set.empty[Gazetteer.PointAreaKinds])
