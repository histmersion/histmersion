package com.histmersion.util.basemap

import com.histmersion.util.nonempty.NonEmptyVector
import java.nio.charset.StandardCharsets
import munit.FunSuite

final class VectorTilesSuite extends FunSuite:
  private def field(number: Int, bytes: Vector[Byte]): Vector[Byte] =
    Vector(((number << 3) | 2).toByte, bytes.size.toByte) ++ bytes

  private def text(value: String): Vector[Byte] = value.getBytes(StandardCharsets.UTF_8).toVector

  private def feature(value: Int, geometry: Int): Vector[Byte] =
    field(
      2,
      field(2, Vector[Byte](0, value.toByte, 1, 2)) ++ Vector[Byte](24, geometry.toByte) ++ field(
        4,
        Vector[Byte](9, 0, 0)
      )
    )

  private val water: Vector[Byte] =
    field(1, text("water")) ++ feature(value = 0, geometry = 1) ++ feature(value = 1, geometry = 2) ++
      field(3, text("kind")) ++ field(3, text("name")) ++
      field(4, field(1, text("sea"))) ++ field(4, field(1, text("river"))) ++ field(4, field(1, text("a name")))
  private val tile: Vector[Byte] =
    field(3, water) ++ field(3, field(1, text("roads")) ++ feature(value = 0, geometry = 2))

  test("a selection preserves an unfiltered layer's bytes"):
    assertEquals(
      VectorTiles
        .subset(tile, VectorTiles.Spec.lifted("water"), None, PmTiles.Zoom(3))
        .flatMap(bytes => PmTiles.gunzip(bytes).left.map(NonEmptyVector.one(_))),
      Right(field(3, water))
    )

  test("geometry and kind selection rebuild the property dictionaries"):
    val selected = VectorTiles.subset(
      tile,
      VectorTiles.Spec.lifted("water:p~sea"),
      Some(VectorTiles.Keys.lifted("kind")),
      PmTiles.Zoom(3)
    )
    val expected = field(
      3,
      field(1, text("water")) ++ field(
        2,
        field(2, Vector[Byte](0, 0)) ++ Vector[Byte](24, 1) ++ field(4, Vector[Byte](9, 0, 0))
      ) ++ field(3, text("kind")) ++ field(4, field(1, text("sea")))
    )
    assertEquals(
      selected.flatMap(bytes => PmTiles.gunzip(bytes).left.map(NonEmptyVector.one(_))),
      Right(expected)
    )

  test("a zoom gate that excludes every layer returns an empty tile"):
    assertEquals(
      VectorTiles.subset(tile, VectorTiles.Spec.lifted("water@5"), None, PmTiles.Zoom(4)),
      Right(Vector.empty)
    )

  test("a malformed selection or protobuf is refused"):
    assert(VectorTiles.subset(tile, VectorTiles.Spec.lifted("water:q"), None, PmTiles.Zoom(3)).isLeft)
    assert(VectorTiles.subset(Vector[Byte](26, 127), VectorTiles.Spec.lifted("water"), None, PmTiles.Zoom(3)).isLeft)

  test("drop rules remove a whole layer and named kinds while preserving others"):
    val selected =
      VectorTiles.drop(PmTiles.gzip(tile), PmTiles.Compression.Gzip, Basemap.VectorDrop("roads; water river"))
    val expected = field(
      3,
      field(1, text("water")) ++ feature(value = 0, geometry = 1) ++
        field(3, text("kind")) ++ field(3, text("name")) ++
        field(4, field(1, text("sea"))) ++ field(4, field(1, text("river"))) ++ field(4, field(1, text("a name")))
    )
    assertEquals(selected.flatMap(bytes => PmTiles.gunzip(bytes).left.map(NonEmptyVector.one(_))), Right(expected))

  test("drop rules reject duplicate layers and mixed spare and drop kinds"):
    assert(VectorTiles.validateDrop(Basemap.VectorDrop("water; water sea")).isLeft)
    assert(VectorTiles.validateDrop(Basemap.VectorDrop("water sea +river")).isLeft)

  test("an empty drop rule still rejects malformed vector bytes"):
    assert(VectorTiles.drop(Vector[Byte](26, 127), PmTiles.Compression.None, Basemap.VectorDrop("")).isLeft)
    assert(VectorTiles.drop(Vector[Byte](26, 127), PmTiles.Compression.Gzip, Basemap.VectorDrop("")).isLeft)
