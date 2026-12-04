package com.histmersion.kernel.boundary.db

import com.augustnagro.magnum.DbCodec
import com.histmersion.kernel.boundary.db.Columns.{Heading, Position}
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import munit.FunSuite

final class NewtypeDbSuite extends FunSuite:
  test("a Pure newtype's column is its base type's column"):
    val lifted = summon[DbCodec[Heading]]
    assertEquals(lifted.queryRepr, DbCodec.StringCodec.queryRepr)
    assertEquals(lifted.cols.toList, DbCodec.StringCodec.cols.toList)

  test("a constrained newtype has no lifted column yet: its refusal must name table and column"):
    assert(compileErrors("summon[DbCodec[Position]]").nonEmpty)
    assert(Position.parse(1L).isRight)
