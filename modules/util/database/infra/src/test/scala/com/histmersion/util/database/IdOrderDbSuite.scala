package com.histmersion
package util.database

import domain.kernel.entity.Id
import kernel.boundary.db.NewtypeDb.given
import util.database.Sql.rows

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.util.UUID

final class IdOrderDbSuite extends FunSuite:
  test("the kernel UUID comparator agrees with PostgreSQL at both signed-long boundaries"):
    TestDatabase.scratch("uuid_order", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, Instance.Holder("uuid-order-suite")) { database =>
        val expected = Vector(
          "00000000-0000-0000-7fff-ffffffffffff",
          "00000000-0000-0000-8000-000000000000",
          "7fffffff-ffff-ffff-ffff-ffffffffffff",
          "80000000-0000-0000-0000-000000000000"
        )
          .map(text => Id.of[IdOrderDbSuite](UUID.fromString(text).nn))
        val found = database.transactor.read(
          sql"""SELECT uid FROM
          (VALUES (${expected(3)}), (${expected(1)}), (${expected(2)}), (${expected(
              0
            )})) AS candidates(uid) ORDER BY uid"""
            .query[Id[IdOrderDbSuite]]
            .rows
        )
        assertEquals(found, Right(expected))
        assertEquals(found.map(_.reverse.sortWith(_.precedes(_))), Right(expected))
      }
    }
