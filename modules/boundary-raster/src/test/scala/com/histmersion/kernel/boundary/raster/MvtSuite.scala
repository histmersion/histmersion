package com.histmersion
package kernel.boundary.raster

import munit.FunSuite

import java.util.HexFormat

final class MvtSuite extends FunSuite:
  test("runtime coordinates are checked before geometry deltas can overflow") {
    assertEquals(Mvt.X.coordinate(-1073741824).map(Mvt.X.int), Right(-1073741824))
    assertEquals(Mvt.Y.coordinate(1073741823).map(Mvt.Y.int), Right(1073741823))
    assert(Mvt.X.coordinate(Int.MinValue).isLeft)
    assert(Mvt.Y.coordinate(Int.MaxValue).isLeft)
    assertEquals(Mvt.Number.long(Mvt.Number.signed(Long.MinValue)), Long.MinValue)
  }

  test("point geometry uses signed zigzag coordinates") {
    val commands = Mvt.point(Mvt.Position(Mvt.X(5), Mvt.Y(-3)))
    assertEquals(commands.map(Mvt.Command.long), Vector(9L, 10L, 5L))
  }

  test("line deltas continue across parts and omit single-point parts") {
    val commands = Mvt.lines(
      Vector(
        Vector(Mvt.Position(Mvt.X(1), Mvt.Y(1)), Mvt.Position(Mvt.X(3), Mvt.Y(1))),
        Vector(Mvt.Position(Mvt.X(3), Mvt.Y(4)), Mvt.Position(Mvt.X(3), Mvt.Y(6)), Mvt.Position(Mvt.X(0), Mvt.Y(6))),
        Vector(Mvt.Position(Mvt.X(9), Mvt.Y(9)))
      )
    )
    assertEquals(commands.map(Mvt.Command.long), Vector(9L, 2L, 2L, 10L, 4L, 0L, 9L, 0L, 6L, 18L, 0L, 4L, 5L, 0L))
    assertEquals(Mvt.lines(Vector.empty), Vector.empty)
  }

  test("encode the canonical label layout with stable dictionaries, signed values and extent 4096") {
    val layer = Mvt.Layer(
      Mvt.Name("physical"),
      Vector(
        Mvt.Feature(
          Mvt.Kind.Point,
          Mvt.point(Mvt.Position(Mvt.X(5), Mvt.Y(-3))),
          Vector(
            Mvt.Key("kind") -> Mvt.Value.Text(Mvt.Text("peak")),
            Mvt.Key("min_zoom") -> Mvt.Value.Integer(Mvt.Number(7L)),
            Mvt.Key("elevation") -> Mvt.Value.Integer(Mvt.Number(-2L))
          )
        )
      )
    )
    val expected = HexFormat
      .of()
      .parseHex(
        "1a4b78020a08706879736963616c120f120600000101020218012203090a051a046b696e641a086d696e5f7a6f6f6d1a09656c65766174696f6e22060a047065616b2202300e22023003288020"
      )
      .toVector
    assertEquals(Mvt.tile(Vector(layer)), expected)
  }

  test("integer and text values remain distinct and repeated dictionaries are shared") {
    val feature = Mvt.Feature(
      Mvt.Kind.Point,
      Mvt.point(Mvt.Position(Mvt.X(0), Mvt.Y(0))),
      Vector(
        Mvt.Key("number") -> Mvt.Value.Integer(Mvt.Number(7L)),
        Mvt.Key("text") -> Mvt.Value.Text(Mvt.Text("7"))
      )
    )
    val encoded = Mvt.tile(Vector(Mvt.Layer(Mvt.Name("x"), Vector(feature, feature))))
    val expected = HexFormat
      .of()
      .parseHex(
        "1a3d78020a0178120d12040000010118012203090000120d120400000101180122030900001a066e756d6265721a04746578742202300e22030a0137288020"
      )
      .toVector
    assertEquals(encoded, expected)
  }
