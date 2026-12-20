package com.histmersion
package util.database

import Sql.{rows, streamed, written}
import com.augustnagro.magnum.{sql, SqlException}
import munit.FunSuite

import java.util.concurrent.atomic.AtomicInteger

final class SqlObserverSuite extends FunSuite:
  test("SQL observation brackets reads, writes, streams and failures without leaking a transaction"):
    val entered = AtomicInteger(0)
    val left = AtomicInteger(0)
    val observer = new Sql.Observer:
      def enter(): Unit =
        val _ = entered.incrementAndGet()
      def leave(): Unit =
        val _ = left.incrementAndGet()
    TestDatabase.scratch("sql_observed", start = TestDatabase.Start.Empty) { settings =>
      Database
        .open(settings, Instance.Holder("sql-observed"), observer) { database =>
          assertEquals(database.transactor.read(sql"SELECT 1".query[Int].rows), Right(Vector(1)))
          assertEquals(database.transactor.write(Right(sql"CREATE TABLE sample (id int)".update.written)), Right(0))
          val found = database.transactor.read(
            sql"SELECT generate_series(1,3)".query[Int].streamed(Sql.FetchSize(2))(_.toVector)
          )
          assertEquals(found, Right(Vector(1, 2, 3)))
          val _ = intercept[SqlException](database.transactor.read(sql"SELECT 'bad'::int".query[Int].rows))
          assertEquals(database.transactor.read(sql"SELECT 2".query[Int].rows), Right(Vector(2)))
          assertEquals(entered.get(), 5)
          assertEquals(left.get(), entered.get())
        }
        .fold(problems => fail(problems.toString), identity)
    }
