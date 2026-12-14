package com.histmersion
package config.catalogue

import domain.catalogue.gazetteer.Gazetteer

import io.scalaland.chimney.dsl.*
import munit.FunSuite

final class PointAreaKindsSuite extends FunSuite:
  test("the Chimney config conversion preserves custom and disabled pruning policies"):
    val configured = PlacesConfig
      .PointAreaKinds(" Region, CUSTOM ,region ")
      .transformInto[Gazetteer.PointAreaKinds]
    assertEquals(
      Gazetteer.PointAreaKinds.listed(configured),
      Set(Gazetteer.PointAreaKinds("region"), Gazetteer.PointAreaKinds("custom"))
    )
    assertEquals(
      Gazetteer.PointAreaKinds.listed(PlacesConfig.PointAreaKinds("").transformInto[Gazetteer.PointAreaKinds]),
      Set.empty[Gazetteer.PointAreaKinds]
    )
