package com.histmersion
package server

import domain.catalogue.maptiles.{MapTileService, MvtWriter, TileFeatures}

import munit.FunSuite

final class VectorTileFeatureSuite extends FunSuite:
  private def point(uid: TileFeatures.Text): TileFeatures.Point =
    TileFeatures.Point(
      TileFeatures.X(10),
      TileFeatures.Y(20),
      Vector(
        TileFeatures.Key.Uid -> TileFeatures.Value.Text(uid),
        TileFeatures.Key.Caption -> TileFeatures.Value.Text(TileFeatures.Text("the plan")),
        TileFeatures.Key.PeriodStart -> TileFeatures.Value.Whole(TileFeatures.Whole(-1600L))
      )
    )

  test("written features read back in order with their text properties through the shared dictionary"):
    val written = MvtWriter()
      .encode(
        MapTileService.Layer.Media,
        TileFeatures(Vector(point(TileFeatures.Text("a")), point(TileFeatures.Text("b"))))
      )
      .fold(problems => fail(problems.toString), identity)
    assertEquals(
      VectorTileFeature.decoded(written),
      Vector(
        VectorTileFeature(Map("uid" -> "a", "caption" -> "the plan")),
        VectorTileFeature(Map("uid" -> "b", "caption" -> "the plan"))
      )
    )

  test("an empty tile holds no features"):
    assertEquals(VectorTileFeature.decoded(Vector.empty), Vector.empty)
