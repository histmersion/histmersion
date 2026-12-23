package com.histmersion
package web.kernel.map

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

final class ViewportLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val camera: Gen[Camera] =
    for
      latitude <- Gen.choose(-80.0, 80.0)
      longitude <- Gen.choose(-179.0, 179.0)
      zoom <- Gen.choose(0.0, 18.0)
    yield Camera(Position(Latitude.degrees(latitude), Longitude.degrees(longitude)), Zoom.level(zoom))

  private val pixels: Gen[Viewport.Pixels] = Gen.choose(1.0, 4000.0).map(Viewport.Pixels.of)

  private def span(bounds: Bounds): Double =
    val across = bounds.east.inDegrees - bounds.west.inDegrees
    if across < 0 then across + 360.0 else across

  test("the viewport's bounds contain its centre"):
    holds(
      Prop.forAll(camera, pixels, pixels)((at, width, height) =>
        Viewport(at, width = width, height = height).bounds.contains(at.centre)
      )
    )

  test("a shown viewport has an area; a hidden map's (no pixels) has none"):
    holds(
      Prop.forAll(camera.suchThat(_.zoom.inLevels <= 16.0), pixels, pixels)((at, width, height) =>
        !Viewport(at, width = width, height = height).bounds.collapsed &&
          Viewport(at, width = Viewport.Pixels.of(0.0), height = Viewport.Pixels.of(0.0)).bounds.collapsed
      )
    )

  test("one zoom level in halves the longitudes a viewport spans"):
    holds(Prop.forAll(camera.suchThat(_.zoom.inLevels >= 3.0), pixels, pixels) { (at, width, height) =>
      val wide = span(Viewport(at, width = width, height = height).bounds)
      val close =
        span(Viewport(Camera(at.centre, Zoom.level(at.zoom.inLevels + 1.0)), width = width, height = height).bounds)
      (wide / 2.0 - close).abs < 1e-6
    })

  test("a viewport wider than the world spans every longitude"):
    val camera = Camera(Position(Latitude.degrees(0.0), Longitude.degrees(30.0)), Zoom.level(0.0))
    val bounds =
      Viewport(camera, width = Viewport.Pixels.of(1200.0), height = Viewport.Pixels.of(600.0)).bounds
    assertEquals(bounds.west, Longitude.west)
    assertEquals(bounds.east, Longitude.east)

  test("the tiles of a viewport cover its centre at its zoom's level"):
    holds(Prop.forAll(camera, pixels, pixels) { (at, width, height) =>
      val tiles = Viewport(at, width = width, height = height).tiles(Tile.Level.at(14))
      tiles.contains(Tile.containing(at.centre, at.zoom.tileLevel(Tile.Level.at(14))))
    })

  test("a camera reads back from what it writes, to its rounding"):
    holds(Prop.forAll(camera) { at =>
      Camera.read(at.written).exists(read => read.written == at.written)
    })

  test("a malformed camera is refused, never guessed"):
    assertEquals(Camera.read("91,0,3"), None)
    assertEquals(Camera.read("0,181,3"), None)
    assertEquals(Camera.read("0,0,23"), None)
    assertEquals(Camera.read("0,0"), None)
    assertEquals(Camera.read("north,0,3"), None)
    assertEquals(
      Camera.read("41.9,12.5,5"),
      Some(Camera(Position(Latitude.degrees(41.9), Longitude.degrees(12.5)), Zoom.level(5.0)))
    )
