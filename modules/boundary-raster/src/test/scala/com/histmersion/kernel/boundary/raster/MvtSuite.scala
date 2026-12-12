package com.histmersion
package kernel.boundary.raster

import munit.FunSuite

import java.lang.Double as JDouble
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat

import scala.util.Random

final class MvtSuite extends FunSuite:
  final private case class Field(number: Int, wire: Int, bytes: Vector[Byte])

  private def readVarint(bytes: Vector[Byte]): Long =
    assert(bytes.nonEmpty && bytes.size <= 10)
    assertEquals(bytes.last & 128, 0)
    bytes.zipWithIndex.foldLeft(0L) { case (value, (byte, index)) =>
      value | ((byte & 127L) << (index * 7))
    }

  private def fields(bytes: Vector[Byte]): Vector[Field] =
    val result = Vector.newBuilder[Field]
    var at = 0
    def integer(): Vector[Byte] =
      val start = at
      while at < bytes.size && (bytes(at) & 128) != 0 do at += 1
      assert(at < bytes.size)
      at += 1
      bytes.slice(start, at)
    while at < bytes.size do
      val tag = readVarint(integer()).toInt
      val wire = tag & 7
      val value = wire match
        case 0 => integer()
        case 1 =>
          val held = bytes.slice(at, at + 8)
          at += 8
          held
        case 2 =>
          val length = readVarint(integer()).toInt
          val held = bytes.slice(at, at + length)
          assertEquals(held.size, length)
          at += length
          held
        case _ => fail(s"unexpected wire type $wire")
      result += Field(number = tag >>> 3, wire = wire, bytes = value)
    assertEquals(at, bytes.size)
    result.result()

  private def point(properties: Vector[(Mvt.Key, Mvt.Value)]): Mvt.Feature =
    Mvt.Feature(Mvt.Kind.Point, Mvt.point(Mvt.Position(Mvt.X(0), Mvt.Y(0))), properties)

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

  test("encode the catalogue point layout with doubles, flags and first-use dictionaries") {
    val first = Mvt.Feature(
      Mvt.Kind.Point,
      Mvt.point(Mvt.Position(Mvt.X(10), Mvt.Y(20))),
      Vector(
        Mvt.Key("k") -> Mvt.Value.Text(Mvt.Text("a")),
        Mvt.Key("n") -> Mvt.Value.Integer(Mvt.Number(-3L)),
        Mvt.Key("lo") -> Mvt.Value.Real(Mvt.Real(-1500.5))
      )
    )
    val second = Mvt.Feature(
      Mvt.Kind.Point,
      Mvt.point(Mvt.Position(Mvt.X(4095), Mvt.Y(0))),
      Vector(
        Mvt.Key("k") -> Mvt.Value.Text(Mvt.Text("b")),
        Mvt.Key("f") -> Mvt.Value.Flag(Mvt.Flag.On),
        Mvt.Key("n") -> Mvt.Value.Integer(Mvt.Number(-3L))
      )
    )
    val expected = HexFormat
      .of()
      .parseHex(
        "1a5978020a057369746573120f120600000101020218012203091428121012060003030401011801220409fe3f001a016b1a016e1a026c6f1a016622030a01612202300522091900000000007297c022030a016222023801288020"
      )
      .toVector
    assertEquals(Mvt.tile(Vector(Mvt.Layer(Mvt.Name("sites"), Vector(first, second)))), expected)
  }

  test("the captured sites/11/1220/775 tile retains its oracle length and SHA-256") {
    val site = Mvt.Feature(
      Mvt.Kind.Point,
      Mvt.point(Mvt.Position(Mvt.X(3422), Mvt.Y(1352))),
      Vector(
        Mvt.Key("z") -> Mvt.Value.Integer(Mvt.Number(11L)),
        Mvt.Key("k") -> Mvt.Value.Text(Mvt.Text("zz_hill")),
        Mvt.Key("id") -> Mvt.Value.Text(Mvt.Text("zz_hill")),
        Mvt.Key("label") -> Mvt.Value.Text(Mvt.Text("Zzhill")),
        Mvt.Key("kind") -> Mvt.Value.Text(Mvt.Text("site")),
        Mvt.Key("basis") -> Mvt.Value.Text(Mvt.Text("dated")),
        Mvt.Key("periodStart") -> Mvt.Value.Integer(Mvt.Number(-1650L)),
        Mvt.Key("periodEnd") -> Mvt.Value.Integer(Mvt.Number(-1180L))
      )
    )
    val bytes = Mvt.tile(Vector(Mvt.Layer(Mvt.Name("sites"), Vector(site))))
    val digest = MessageDigest.getInstance("SHA-256")
    bytes.foreach(byte => digest.update(byte))
    assertEquals(bytes.size, 150)
    assertEquals(
      HexFormat.of().formatHex(digest.digest()),
      "8349dabc7e2ef6321f6814648bd84c3c0d9cab12a8bd8ee02ea3a219194434a0"
    )
  }

  test("omit empty layers and preserve the order of populated layers") {
    val empty = Mvt.Layer(Mvt.Name("empty"), Vector.empty)
    val sites = Mvt.Layer(Mvt.Name("sites"), Vector(point(Vector.empty)))
    val events = Mvt.Layer(Mvt.Name("events"), Vector(point(Vector.empty)))
    assertEquals(Mvt.tile(Vector.empty), Vector.empty)
    assertEquals(Mvt.tile(Vector(empty, empty)), Vector.empty)
    assertEquals(Mvt.tile(Vector(empty, sites, empty, events)), Mvt.tile(Vector(sites)) ++ Mvt.tile(Vector(events)))
  }

  test("signed integers round trip across every varint width and the full long range") {
    val random = new Random(11L)
    val boundaries = (0 until 64).toVector.flatMap { shift =>
      val value = 1L << shift
      Vector(value, value - 1L, -value, -value + 1L)
    }
    val numbers =
      (Vector(Long.MinValue, Long.MaxValue, 0L) ++ boundaries ++ Vector.fill(200)(random.nextLong())).distinct
    val features = numbers.map(number => point(Vector(Mvt.Key("n") -> Mvt.Value.Integer(Mvt.Number.signed(number)))))
    val layer = fields(fields(Mvt.tile(Vector(Mvt.Layer(Mvt.Name("integers"), features)))).head.bytes)
    val decoded = layer.filter(_.number == 4).map { value =>
      val integer = fields(value.bytes)
      assertEquals(integer.size, 1)
      assertEquals(integer.head.number, 6)
      assertEquals(integer.head.wire, 0)
      val zigzag = readVarint(integer.head.bytes)
      (zigzag >>> 1) ^ -(zigzag & 1L)
    }
    assertEquals(decoded, numbers)
  }

  test("real properties use little-endian IEEE doubles, including signed zero and canonical NaN") {
    val numbers =
      Vector(0.0, -0.0, -1500.5, Double.MinPositiveValue, Double.MaxValue, Double.PositiveInfinity, Double.NaN)
    numbers.foreach { number =>
      val feature = point(Vector(Mvt.Key("real") -> Mvt.Value.Real(Mvt.Real.decimal(number))))
      val layer = fields(fields(Mvt.tile(Vector(Mvt.Layer(Mvt.Name("real"), Vector(feature))))).head.bytes)
      val value = fields(layer.find(_.number == 4).get.bytes)
      assertEquals(value.size, 1)
      assertEquals(value.head.number, 3)
      assertEquals(value.head.wire, 1)
      val bits = value.head.bytes.zipWithIndex.foldLeft(0L) { case (held, (byte, index)) =>
        held | ((byte & 255L) << (index * 8))
      }
      assertEquals(bits, JDouble.doubleToLongBits(number))
    }
  }

  test("text, integer, double and flags keep separate dictionary entries") {
    val values = Vector(
      Mvt.Value.Text(Mvt.Text("1")),
      Mvt.Value.Integer(Mvt.Number(1L)),
      Mvt.Value.Real(Mvt.Real(1.0)),
      Mvt.Value.Flag(Mvt.Flag.On),
      Mvt.Value.Flag(Mvt.Flag.Off)
    )
    val feature = point(values.map(value => Mvt.Key("value") -> value))
    val layer = fields(fields(Mvt.tile(Vector(Mvt.Layer(Mvt.Name("typed"), Vector(feature, feature))))).head.bytes)
    assertEquals(layer.count(_.number == 3), 1)
    val entries = layer.filter(_.number == 4).map(value => fields(value.bytes).head)
    assertEquals(entries.map(_.number), Vector(1, 6, 3, 7, 7))
    assertEquals(entries.takeRight(2).map(value => readVarint(value.bytes)), Vector(1L, 0L))
  }

  test("point geometry round trips across the admitted coordinate range") {
    val random = new Random(12L)
    val coordinates = Vector(-1073741824, -1, 0, 1, 1073741823) ++ Vector.fill(200)(random.nextInt() >> 1)
    coordinates.zip(coordinates.reverse).foreach { (x, y) =>
      val position = Mvt.Position(Mvt.X.coordinate(x).toOption.get, Mvt.Y.coordinate(y).toOption.get)
      val commands = Mvt.point(position).map(Mvt.Command.long)
      assertEquals(commands.size, 3)
      assertEquals(commands.head, 9L)
      val decoded = commands.tail.map(value => (value >>> 1) ^ -(value & 1L))
      assertEquals(decoded, Vector(x.toLong, y.toLong))
    }
  }

  test("names, property keys and values preserve Unicode bytes without normalization") {
    val name = "sites é\u0301𐐀"
    val key = "lieu É𐐀"
    val text = "café e\u0301𐐀"
    val feature =
      point(Vector(Mvt.Key.lift.carried(Mvt.Text("lieu É𐐀")) -> Mvt.Value.Text(Mvt.Text("café e\u0301𐐀"))))
    val layer = fields(fields(Mvt.tile(Vector(Mvt.Layer(Mvt.Name("sites é\u0301𐐀"), Vector(feature))))).head.bytes)
    assertEquals(layer.find(_.number == 1).get.bytes, name.getBytes(StandardCharsets.UTF_8).toVector)
    assertEquals(layer.find(_.number == 3).get.bytes, key.getBytes(StandardCharsets.UTF_8).toVector)
    val value = fields(layer.find(_.number == 4).get.bytes).head
    assertEquals(value.number, 1)
    assertEquals(value.bytes, text.getBytes(StandardCharsets.UTF_8).toVector)
  }
