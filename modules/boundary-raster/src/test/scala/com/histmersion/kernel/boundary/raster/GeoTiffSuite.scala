package com.histmersion
package kernel.boundary.raster

import munit.FunSuite

import java.nio.{ByteBuffer, ByteOrder}
import java.util.concurrent.atomic.AtomicInteger

final class GeoTiffSuite extends FunSuite:
  private def limits: GeoTiff.Limits = GeoTiff.Limits(GeoTiff.Length(2048), GeoTiff.Rows(100))

  final private case class Entry(tag: Int, kind: Int, count: Int, value: Long)

  private def fixture(
      point: Boolean = false,
      change: Map[Int, Long] = Map.empty,
      missing: Set[Int] = Set.empty,
      extra: Vector[Entry] = Vector.empty
  ): Vector[Byte] =
    val fields: Vector[Entry] = Vector(
      Entry(tag = 256, kind = 4, count = 1, value = 3L),
      Entry(tag = 257, kind = 4, count = 1, value = 3L),
      Entry(tag = 258, kind = 3, count = 1, value = 16L),
      Entry(tag = 259, kind = 3, count = 1, value = 1L),
      Entry(tag = 273, kind = 4, count = 2, value = 1000L),
      Entry(tag = 277, kind = 3, count = 1, value = 1L),
      Entry(tag = 278, kind = 4, count = 1, value = 2L),
      Entry(tag = 284, kind = 3, count = 1, value = 1L),
      Entry(tag = 339, kind = 3, count = 1, value = 2L),
      Entry(tag = 33550, kind = 12, count = 3, value = 1024L),
      Entry(tag = 33922, kind = 12, count = 6, value = 1048L),
      Entry(tag = 34735, kind = 3, count = 8, value = 1096L),
      Entry(tag = 42113, kind = 2, count = 7, value = 1120L)
    )
    val selected: Vector[Entry] = (fields ++ extra).filterNot(entry => missing.contains(entry.tag))
    val out = ByteBuffer.allocate(2048).order(ByteOrder.LITTLE_ENDIAN)
    val _ = out.put(73.toByte).put(73.toByte).putShort(42.toShort).putInt(8).putShort(selected.size.toShort)
    selected.foreach { entry =>
      val value = change.getOrElse(entry.tag, entry.value)
      val _ = out.putShort(entry.tag.toShort).putShort(entry.kind.toShort).putInt(entry.count)
      if entry.kind == 3 && entry.count == 1 then
        val _ = out.putShort(value.toShort).putShort(0.toShort)
      else
        val _ = out.putInt(value.toInt)
    }
    val _ = out.putInt(0).position(1000).putInt(4096).putInt(8192).position(1024)
    val _ = out.putDouble(0.5).putDouble(0.5).putDouble(0.0).position(1048)
    val _ = out.putDouble(0.0).putDouble(0.0).putDouble(0.0).putDouble(20.0).putDouble(50.0).putDouble(0.0)
    val _ = out
      .position(1096)
      .putShort(1.toShort)
      .putShort(1.toShort)
      .putShort(0.toShort)
      .putShort(1.toShort)
      .putShort(1025.toShort)
      .putShort(0.toShort)
      .putShort(1.toShort)
      .putShort((if point then 2 else 1).toShort)
    val _ = out.position(1120)
    "-32768\u0000".foreach { char =>
      val _ = out.put(char.toByte)
    }
    val _ = out.position(0).limit(2048)
    Vector.fill(out.remaining())(out.get())

  private def reader(bytes: Vector[Byte]): GeoTiff.Reader = new GeoTiff.Reader:
    def read(offset: GeoTiff.Offset, length: GeoTiff.Length): Either[GeoTiff.Problem, Vector[Byte]] =
      val at = GeoTiff.Offset.long(offset).toInt
      Right(bytes.slice(at, at + GeoTiff.Length.int(length)))

  private def parsed(bytes: Vector[Byte]): Either[GeoTiff.Problem, GeoTiff.Grid] =
    GeoTiff.parse(bytes.take(8), reader(bytes), limits)

  private def doubleAt(bytes: Vector[Byte], offset: Int, value: Double): Vector[Byte] =
    val encoded = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(value).array().toVector
    bytes.patch(offset, encoded, 8)

  test("geographic windows retain just intersecting grid cells and reject empty intersections") {
    val grid = parsed(fixture()).fold(problem => fail(problem.toString), identity)
    val window = grid
      .window(GeoTiff.Degrees(20.5), GeoTiff.Degrees(49.0), GeoTiff.Degrees(21.0), GeoTiff.Degrees(49.5))
      .getOrElse(fail("no window"))
    assertEquals((GeoTiff.Row.int(window.firstRow), GeoTiff.Row.int(window.lastRow)), (1, 1))
    assertEquals((GeoTiff.Column.int(window.firstColumn), GeoTiff.Column.int(window.lastColumn)), (1, 1))
    assert(window.contains(GeoTiff.Column(1), GeoTiff.Row(1)))
    assert(!window.contains(GeoTiff.Column(0), GeoTiff.Row(1)))
    assert(!window.contains(GeoTiff.Column(1), GeoTiff.Row(0)))
    assertEquals(
      grid.window(GeoTiff.Degrees(21.5), GeoTiff.Degrees(48.5), GeoTiff.Degrees(22.0), GeoTiff.Degrees(50.0)),
      None
    )
    assertEquals(
      grid.window(GeoTiff.Degrees(Double.NaN), GeoTiff.Degrees(48.5), GeoTiff.Degrees(22.0), GeoTiff.Degrees(50.0)),
      None
    )
  }

  test("row runs coalesce contiguous strips and split at the request budget or physical gaps") {
    val grid = parsed(fixture()).fold(problem => fail(problem.toString), identity)
    val window = grid
      .window(GeoTiff.Degrees(19.0), GeoTiff.Degrees(48.0), GeoTiff.Degrees(22.0), GeoTiff.Degrees(51.0))
      .getOrElse(fail("no window"))
    val runs = grid.runs(window, GeoTiff.Length(12)).fold(problem => fail(problem.toString), identity)
    assertEquals(
      runs.map(run =>
        (
          GeoTiff.Row.int(run.firstRow),
          GeoTiff.Rows.int(run.rows),
          GeoTiff.Offset.long(run.offset),
          GeoTiff.Length.int(run.length)
        )
      ),
      Vector((0, 2, 4096L, 12), (2, 1, 8192L, 6))
    )
    assertEquals(
      grid.runs(window, GeoTiff.Length(6)).map(_.map(run => GeoTiff.Length.int(run.length))),
      Right(Vector(6, 6, 6))
    )
    assertEquals(grid.runs(window, GeoTiff.Length(5)), Left(GeoTiff.Problem.FieldTooLarge))
    assertEquals(grid.runs(window, GeoTiff.Length(0)), Left(GeoTiff.Problem.FieldTooLarge))
  }

  test("signed elevations decode at bounded offsets without wrapping truncated input") {
    val bytes = Vector[Byte](0, -128, -1, 127, -1, -1)
    assertEquals(GeoTiff.Elevation.read(bytes, GeoTiff.Offset(0L)).map(GeoTiff.Elevation.short), Right(Short.MinValue))
    assertEquals(GeoTiff.Elevation.read(bytes, GeoTiff.Offset(2L)).map(GeoTiff.Elevation.short), Right(Short.MaxValue))
    assertEquals(GeoTiff.Elevation.read(bytes, GeoTiff.Offset(4L)).map(GeoTiff.Elevation.short), Right((-1).toShort))
    Vector(-1L, 5L, Long.MaxValue).foreach(offset =>
      assertEquals(GeoTiff.Elevation.read(bytes, GeoTiff.Offset.of(offset)), Left(GeoTiff.Problem.Incomplete))
    )
  }

  test("far-away windows cannot wrap integer bounds and a window from a larger grid is refused") {
    val grid = parsed(fixture()).fold(problem => fail(problem.toString), identity)
    assertEquals(
      grid.window(
        GeoTiff.Degrees(-Double.MaxValue),
        GeoTiff.Degrees(-Double.MaxValue),
        GeoTiff.Degrees(-Double.MaxValue / 2.0),
        GeoTiff.Degrees(Double.MaxValue)
      ),
      None
    )
    assertEquals(
      grid.window(
        GeoTiff.Degrees(Double.MaxValue / 2.0),
        GeoTiff.Degrees(-Double.MaxValue),
        GeoTiff.Degrees(Double.MaxValue),
        GeoTiff.Degrees(Double.MaxValue)
      ),
      None
    )
    val window = grid
      .window(GeoTiff.Degrees(19.0), GeoTiff.Degrees(48.0), GeoTiff.Degrees(22.0), GeoTiff.Degrees(51.0))
      .getOrElse(fail("no window"))
    val smaller = parsed(fixture(change = Map(256 -> 1L, 257 -> 1L))).fold(problem => fail(problem.toString), identity)
    assertEquals(smaller.runs(window, GeoTiff.Length(12)), Left(GeoTiff.Problem.Bounds))
  }

  test("read signed 16-bit strips through ranges and retain fixed GeoTIFF metadata") {
    val grid = parsed(fixture()).toOption.get
    assertEquals(Raster.Width.int(grid.width), 3)
    assertEquals(Raster.Height.int(grid.height), 3)
    assertEquals(grid.rowOffsets.map(GeoTiff.Offset.long), Vector(4096L, 4102L, 8192L))
    assertEquals(GeoTiff.Degrees.double(grid.west), 20.0)
    assertEquals(GeoTiff.Degrees.double(grid.north), 50.0)
    assertEquals(GeoTiff.Step.double(grid.stepX), 0.5)
    assertEquals(GeoTiff.Step.double(grid.stepY), 0.5)
    assertEquals(grid.noData.map(GeoTiff.Elevation.short), Some((-32768).toShort))
  }

  test("a complete head supplies every directory field without remote reads") {
    val calls = AtomicInteger(0)
    val noReads = new GeoTiff.Reader:
      def read(offset: GeoTiff.Offset, length: GeoTiff.Length): Either[GeoTiff.Problem, Vector[Byte]] =
        val _ = calls.incrementAndGet()
        Left(GeoTiff.Problem.Incomplete)
    assert(GeoTiff.parse(fixture(), noReads, limits).isRight)
    assertEquals(calls.get(), 0)
  }

  test("PixelIsPoint offsets the georeference by half a pixel") {
    val grid = parsed(fixture(point = true)).toOption.get
    assertEquals(GeoTiff.Degrees.double(grid.west), 19.75)
    assertEquals(GeoTiff.Degrees.double(grid.north), 50.25)
  }

  test("absent optional fields preserve area pixels and absent no-data") {
    val grid = parsed(fixture(missing = Set(259, 277, 278, 284, 34735, 42113))).toOption.get
    assertEquals(GeoTiff.Degrees.double(grid.west), 20.0)
    assertEquals(grid.noData, None)
    assertEquals(grid.rowOffsets.map(GeoTiff.Offset.long), Vector(4096L, 4102L, 4108L))
  }

  test("refuse unsupported bit depth, compression, bands, planar layout and sample type") {
    Vector(258 -> 8L, 259 -> 5L, 277 -> 3L, 284 -> 2L, 339 -> 1L).foreach { field =>
      assertEquals(parsed(fixture(change = Map(field))), Left(GeoTiff.Problem.UnsupportedLayout))
    }
    val tiled = fixture(extra = Vector(Entry(tag = 322, kind = 4, count = 1, value = 16L)))
    assertEquals(parsed(tiled), Left(GeoTiff.Problem.UnsupportedLayout))
  }

  test("refuse missing required metadata and unsupported field types") {
    Vector(256, 257, 258, 273, 33550, 33922).foreach { tag =>
      assertEquals(parsed(fixture(missing = Set(tag))), Left(GeoTiff.Problem.MissingField(GeoTiff.Tag.of(tag))))
    }
    val wrongWidth = fixture().updated(12, 2.toByte)
    assertEquals(parsed(wrongWidth), Left(GeoTiff.Problem.UnsupportedField(GeoTiff.Tag(256))))
  }

  test("refuse malformed signatures and BigTIFF without unchecked reads") {
    val good = fixture()
    (0 until 8).foreach(end => assertEquals(parsed(good.take(end)), Left(GeoTiff.Problem.Signature)))
    assertEquals(parsed(good.updated(0, 77.toByte)), Left(GeoTiff.Problem.Signature))
    assertEquals(parsed(good.updated(2, 43.toByte)), Left(GeoTiff.Problem.UnsupportedVariant))
  }

  test("refuse duplicate directory tags and incomplete range answers") {
    val duplicate = fixture().updated(22, 0.toByte).updated(23, 1.toByte)
    assertEquals(parsed(duplicate), Left(GeoTiff.Problem.DuplicateTag))
    assertEquals(parsed(fixture().take(100)), Left(GeoTiff.Problem.Incomplete))
  }

  test("field and row limits bound allocations before a range is requested") {
    val bytes = fixture()
    assertEquals(
      GeoTiff.parse(bytes.take(8), reader(bytes), GeoTiff.Limits(GeoTiff.Length(8), GeoTiff.Rows(100))),
      Left(GeoTiff.Problem.FieldTooLarge)
    )
    assertEquals(
      GeoTiff.parse(bytes.take(8), reader(bytes), GeoTiff.Limits(GeoTiff.Length(2048), GeoTiff.Rows(2))),
      Left(GeoTiff.Problem.Bounds)
    )
    assertEquals(parsed(fixture(change = Map(256 -> 0L))), Left(GeoTiff.Problem.Bounds))
    assertEquals(parsed(fixture(change = Map(278 -> 0L))), Left(GeoTiff.Problem.Bounds))
  }

  test("refuse non-finite, zero and overflowing georeferences") {
    val bytes = fixture()
    Vector(0.0, -0.5, Double.NaN, Double.PositiveInfinity).foreach { invalid =>
      assertEquals(parsed(doubleAt(bytes, offset = 1024, value = invalid)), Left(GeoTiff.Problem.InvalidScale))
    }
    val overflow =
      doubleAt(doubleAt(bytes, offset = 1024, value = Double.MaxValue), offset = 1048, value = Double.MaxValue)
    assertEquals(parsed(overflow), Left(GeoTiff.Problem.InvalidScale))
  }

  test("refuse an out-of-range no-data value and an absent strip") {
    val invalid = fixture().patch(1120, "-99999\u0000".map(_.toByte).toVector, 7)
    assertEquals(parsed(invalid), Left(GeoTiff.Problem.InvalidNoData))
    val oneStrip = fixture().patch(62, Vector[Byte](1, 0, 0, 0), 4)
    assertEquals(parsed(oneStrip), Left(GeoTiff.Problem.MissingStrip))
  }
