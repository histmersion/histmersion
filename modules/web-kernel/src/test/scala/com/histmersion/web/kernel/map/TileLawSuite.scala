package com.histmersion
package web.kernel.map

import munit.FunSuite
import org.scalacheck.{Gen, Prop, Test}

import scala.math.rint

final class TileLawSuite extends FunSuite:
  private def holds(property: Prop): Unit =
    val result = Test.check(Test.Parameters.default.withMinSuccessfulTests(300), property)
    assert(result.passed, result.status.toString)

  private val tolerance = 1e-9

  private val latitude: Gen[Latitude] = Gen.choose(-85.0, 85.0).map(Latitude.degrees)
  private val longitude: Gen[Longitude] = Gen.choose(-179.999, 179.999).map(Longitude.degrees)
  private val position: Gen[Position] = Gen.zip(latitude, longitude).map(Position.apply)
  private val level: Gen[Tile.Level] = Gen.choose(0, 18).map(Tile.Level.at)

  private def inside(bounds: Bounds, at: Position): Boolean =
    at.longitude.inDegrees >= bounds.west.inDegrees - tolerance &&
      at.longitude.inDegrees <= bounds.east.inDegrees + tolerance &&
      at.latitude.inDegrees >= bounds.south.inDegrees - tolerance &&
      at.latitude.inDegrees <= bounds.north.inDegrees + tolerance

  test("the tile containing a position has bounds that contain it"):
    holds(Prop.forAll(position, level)((at, depth) => inside(Tile.containing(at, depth).bounds, at)))

  test("a tile's indices lie inside its level's grid"):
    holds(Prop.forAll(position, level) { (at, depth) =>
      val tile = Tile.containing(at, depth)
      val across = 1L << depth.depth
      tile.column.index >= 0 && tile.column.index < across && tile.row.index >= 0 && tile.row.index < across
    })

  test("the tiles covering bounds include the tile of every position inside them, once each"):
    holds(Prop.forAll(position, position, Gen.choose(0, 6).map(Tile.Level.at)) { (one, other, depth) =>
      val bounds = Bounds(
        west = Longitude.degrees(one.longitude.inDegrees.min(other.longitude.inDegrees)),
        south = Latitude.degrees(one.latitude.inDegrees.min(other.latitude.inDegrees)),
        east = Longitude.degrees(one.longitude.inDegrees.max(other.longitude.inDegrees)),
        north = Latitude.degrees(one.latitude.inDegrees.max(other.latitude.inDegrees))
      )
      val covering = Tile.covering(bounds, depth)
      covering.contains(Tile.containing(one, depth)) && covering.contains(Tile.containing(other, depth)) &&
      covering.distinct == covering
    })

  test("bounds across the antimeridian are covered on both sides"):
    val bounds = Bounds(
      west = Longitude.degrees(170.0),
      south = Latitude.degrees(-10.0),
      east = Longitude.degrees(-170.0),
      north = Latitude.degrees(10.0)
    )
    val covering = Tile.covering(bounds, Tile.Level.at(3))
    def onEquator(longitude: Double): Tile =
      Tile.containing(Position(Latitude.degrees(0.0), Longitude.degrees(longitude)), Tile.Level.at(3))
    assert(covering.contains(onEquator(175.0)))
    assert(covering.contains(onEquator(-175.0)))
    assert(!covering.contains(onEquator(0.0)))

  test("level zero is the one tile of the world"):
    assertEquals(Tile.covering(Bounds.world, Tile.Level.at(0)).size, 1)
    assertEquals(Tile.covering(Bounds.world, Tile.Level.at(2)).size, 16)

  test("wrapping a longitude is idempotent and lands in [-180, 180)"):
    holds(Prop.forAll(Gen.choose(-1000.0, 1000.0)) { degrees =>
      val wrapped = Longitude.degrees(degrees).wrapped
      wrapped.wrapped == wrapped && wrapped.inDegrees >= -180.0 && wrapped.inDegrees < 180.0 &&
      (((degrees - wrapped.inDegrees) / 360.0) - rint((degrees - wrapped.inDegrees) / 360.0)).abs < tolerance
    })

  test("clamping a latitude to the Mercator square is idempotent"):
    holds(Prop.forAll(Gen.choose(-90.0, 90.0)) { degrees =>
      val clamped = Latitude.degrees(degrees).inMercator
      clamped.inMercator == clamped && clamped.inDegrees.abs <= Latitude.mercatorLimit.inDegrees
    })
