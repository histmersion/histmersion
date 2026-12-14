package com.histmersion
package domain.catalogue.maptiles

import domain.catalogue.places.Place

import munit.FunSuite

import java.util.Random

import scala.math.floor

final class TileGeometrySuite extends FunSuite:
  private val grid = TileGrid(TileCoord.Zoom(11), TileGrid.MaxPoints(3), TileGrid.CellPixels(32), TileGrid.Extent(4096))
  private val world = TileCoord
    .of(z = TileCoord.Zoom(0), x = TileCoord.Column(0L), y = TileCoord.Row(0L), maximum = grid.maximum)
    .toOption
    .get

  test("counted projected cells subtract dated evidence duplicates with the same geometry as the twin"):
    val cells = TileGrid(TileCoord.Zoom(6), TileGrid.MaxPoints(1), TileGrid.CellPixels(32), TileGrid.Extent(4096))
    val c = TileCoord
      .of(z = TileCoord.Zoom(0), x = TileCoord.Column(0L), y = TileCoord.Row(0L), maximum = cells.maximum)
      .toOption
      .get
    val first = TileCell.Candidate(
      TileCell.Key("first"),
      Place.Lat(0.0),
      Place.Lon(0.0),
      None,
      MapTileService.Undated.Exclude,
      Vector.empty,
      Some(TileCell.Projection(x = TileFeatures.Real(0.5), y = TileFeatures.Real(0.5)))
    )
    val second = TileCell.Candidate(
      TileCell.Key("second"),
      Place.Lat(0.0),
      Place.Lon(0.0),
      None,
      MapTileService.Undated.Include,
      Vector.empty,
      Some(TileCell.Projection(x = TileFeatures.Real(0.5), y = TileFeatures.Real(0.5)))
    )
    val dated = TileCell.counted(c, cells, Vector(first, second))
    val undated = TileCell.counted(c, cells, Vector(second))
    assertEquals(GridCell.total(dated = dated, undated = undated), 2L)
    val merged = GridCell.merge(c.z, dated = dated, undated = undated)
    val plain = TileCell.Candidate(
      second.key,
      second.lat,
      second.lon,
      None,
      MapTileService.Undated.Exclude,
      Vector.empty,
      second.projection
    )
    assertEquals(TileFeatures(merged.map(_.feature(c.z, Vector.empty))), TileCell.cells(c, cells, Vector(first, plain)))

  private def item(key: String, lat: Double, lon: Double): TileCell.Candidate =
    TileCell.Candidate(
      TileCell.Key.lifted(key),
      Place.Lat.lifted(lat),
      Place.Lon.lifted(lon),
      None,
      MapTileService.Undated.Exclude,
      Vector(TileFeatures.text(TileFeatures.Key.Id, key))
    )

  test("world bounds, Mercator inverse, ownership and the captured quantization agree"):
    val (w, s, e, n) = world.bounds
    assertEquals(w, -180.0)
    assertEquals(e, 180.0)
    assertEqualsDouble(s, -TileCoord.maximumLatitude, 1e-8)
    assertEqualsDouble(n, TileCoord.maximumLatitude, 1e-8)
    Vector(-80.0, -33.3, 0.0, 12.5, 61.2).foreach { lat =>
      val (_, unit) = TileCoord.mercator(Place.Lat.lifted(lat), Place.Lon(0.0))
      assertEqualsDouble(TileCoord.latitude(unit), lat, 1e-9)
    }
    val tile = TileCoord
      .of(z = TileCoord.Zoom(11), x = TileCoord.Column(1220L), y = TileCoord.Row(775L), maximum = grid.maximum)
      .toOption
      .get
    val (x, y) = tile.units(Place.Lat(40.0), Place.Lon(34.6), grid.extent)
    assertEquals((floor(x).toInt, floor(y).toInt), (3422, 1352))
    val random = Random(11)
    (0 until 200).foreach { _ =>
      val lat = Place.Lat.lifted(random.nextDouble() * 160 - 80)
      val lon = Place.Lon.lifted(random.nextDouble() * 360 - 180)
      val (mx, my) = TileCoord.mercator(lat, lon)
      val z = random.nextInt(12)
      val side = 1L << z
      val column = floor(mx * side).toLong
      val row = floor(my * side).toLong
      val c = TileCoord
        .of(
          z = TileCoord.Zoom.lifted(z),
          x = TileCoord.Column.lifted(column),
          y = TileCoord.Row.lifted(row),
          maximum = grid.maximum
        )
        .toOption
        .get
      val (px, py) = c.units(lat, lon, grid.extent)
      assert(px >= 0 && px < 4096 && py >= 0 && py < 4096)
    }

  test("grouping conserves every item, is independent of input order and never caps the deepest tile"):
    val random = Random(12)
    val candidates = (0 until 1000).toVector.map(i =>
      item(s"key$i", lat = random.nextDouble() * 140 - 70, lon = random.nextDouble() * 350 - 175)
    )
    val grouped = TileCell.cells(world, grid, candidates)
    val count = grouped.points.map { point =>
      point.properties
        .collectFirst { case (TileFeatures.Key.Count, TileFeatures.Value.Whole(n)) => TileFeatures.Whole.rawOf(n) }
        .getOrElse(1L)
    }.sum
    assertEquals(count, 1000L)
    def projection(features: TileFeatures) =
      features.points.map(p => (TileFeatures.X.rawOf(p.x), TileFeatures.Y.rawOf(p.y), p.properties))
    assertEquals(projection(grouped), projection(TileCell.cells(world, grid, candidates.reverse)))
    val tiny = Vector.fill(20)(item("same", lat = 40, lon = 34.6))
    val deep = TileCoord
      .of(z = TileCoord.Zoom(11), x = TileCoord.Column(1220L), y = TileCoord.Row(775L), maximum = grid.maximum)
      .toOption
      .get
    assertEquals(TileCell.cells(deep, grid, tiny).points.size, 20)

  test("the pure item order follows Unicode code points, including supplementary versus BMP private-use characters"):
    val candidates = Vector("a", "é", "Z", "a-", "𐐀", "\uE000").map(item(_, lat = 40, lon = 34.6))
    val all =
      TileCell.cells(world, TileGrid(grid.maximum, TileGrid.MaxPoints(100), grid.pixels, grid.extent), candidates)
    val keys = all.points.map(
      _.properties
        .collectFirst { case (TileFeatures.Key.Id, TileFeatures.Value.Text(key)) => TileFeatures.Text.rawOf(key) }
        .get
    )
    assertEquals(keys, Vector("Z", "a", "a-", "é", "\uE000", "𐐀"))

  test("the byte-bounded cache replaces entries, touches reads and evicts oversized entries"):
    val cache = TileCache()
    val limit = MapTileService.CacheBytes(10L)
    cache.put(MapTileService.CacheKey("a"), Vector.fill(4)(1.toByte), limit)
    cache.put(MapTileService.CacheKey("b"), Vector.fill(4)(2.toByte), limit)
    assert(cache.get(MapTileService.CacheKey("a")).isDefined)
    cache.put(MapTileService.CacheKey("c"), Vector.fill(4)(3.toByte), limit)
    assert(cache.get(MapTileService.CacheKey("b")).isEmpty)
    cache.put(MapTileService.CacheKey("a"), Vector(7.toByte), limit)
    assertEquals(cache.get(MapTileService.CacheKey("a")), Some(Vector(7.toByte)))
    cache.put(MapTileService.CacheKey("huge"), Vector.fill(11)(0.toByte), limit)
    assert(cache.get(MapTileService.CacheKey("huge")).isEmpty)
    cache.clear()
    assert(cache.get(MapTileService.CacheKey("a")).isEmpty)
