package com.histmersion
package util.database

import munit.FunSuite

final class PhysicalStatsSuite extends FunSuite:
  test("tables are listed largest first, a tie broken by name"):
    val sized = Vector(
      PhysicalStats.Table(Schema.Table("places"), Schema.Bytes(8L)),
      PhysicalStats.Table(Schema.Table("sources"), Schema.Bytes(16L)),
      PhysicalStats.Table(Schema.Table("articles"), Schema.Bytes(8L)),
      PhysicalStats.Table(Schema.Table("log_events"), Schema.Bytes(2L))
    )
    assertEquals(
      PhysicalStats.largestFirst(sized).map(_.name),
      Vector(Schema.Table("sources"), Schema.Table("articles"), Schema.Table("places"), Schema.Table("log_events"))
    )

  test("the fixed figures answer their database and their tables in that order"):
    val database = PhysicalStats.Database(PhysicalStats.Name("histmersion_test"), Schema.Bytes(64L))
    val fixed = PhysicalStats.Fixed(
      Right(database),
      Right(
        Vector(
          PhysicalStats.Table(Schema.Table("b"), Schema.Bytes(1L)),
          PhysicalStats.Table(Schema.Table("a"), Schema.Bytes(1L))
        )
      )
    )
    assertEquals(fixed.database, Right(database))
    assertEquals(fixed.tables.map(_.map(_.name)), Right(Vector(Schema.Table("a"), Schema.Table("b"))))
