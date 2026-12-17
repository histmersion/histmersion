package com.histmersion
package util.database

import util.database.Sql.written

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.Duration

final class PhysicalStatsDbSuite extends FunSuite:
  test("the database's name and size and every user table's total size, largest first then by name"):
    TestDatabase.scratch("m8_physical_stats") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m8-physical-stats")) { database =>
        assert(database.migrate().isRight)
        assert(
          database.transactor
            .write(Right(sql"""CREATE TABLE zz_wide (n integer, t text);
              INSERT INTO zz_wide SELECT g, repeat('x', 400) FROM generate_series(1, 2000) g;
              CREATE TABLE zz_b (n integer); CREATE TABLE zz_a (n integer)""".update.written))
            .isRight
        )
        val measured = database.maintenance.database.fold(problems => fail(problems.toString), identity)
        assert(measured.name.toString.endsWith("_test"), measured.name.toString)
        assert(summon[Ordering[Schema.Bytes]].gt(measured.bytes, Schema.Bytes(0L)))
        val tables = database.maintenance.tables.fold(problems => fail(problems.toString), identity)
        assertEquals(tables, PhysicalStats.largestFirst(tables))
        val names = tables.map(_.name)
        assert(names.contains(Schema.Table("sources")))
        assert(!names.exists(name => summon[Ordering[Schema.Table]].equiv(name, Schema.Table("pg_class"))))
        val ours = names.filter(name => Set(Schema.Table("zz_wide"), Schema.Table("zz_a"), Schema.Table("zz_b"))(name))
        assertEquals(ours.headOption, Some(Schema.Table("zz_wide")))
        assertEquals(
          database.quiesce(Duration.ZERO)(_ => database.maintenance.tables.left.toOption.map(_.head)),
          Right(Some(DatabaseProblem.Quiescing))
        )
      }
    }
