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

  test("a constrained newtype's column is its base type's column, checked when read"):
    val checked = summon[DbCodec[Position]]
    assertEquals(checked.queryRepr, DbCodec.LongCodec.queryRepr)
    assertEquals(checked.cols.toList, DbCodec.LongCodec.cols.toList)

  test("a stored refusal is found through the exceptions that wrap it"):
    val refusal = Position.parse(0L).left.getOrElse(fail("0 is not a position"))
    val wrapped = RuntimeException(
      "query failed",
      IllegalStateException("row", StoredRefusal(table = "t", column = "c", refusal = refusal, historical = false))
    )
    assertEquals(StoredRefusal.within(wrapped).map(_.refusal), Some(refusal))
    assertEquals(StoredRefusal.within(RuntimeException("other")), None)
