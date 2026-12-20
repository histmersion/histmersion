package com.histmersion
package util.database

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.PeriodDb.given
import kernel.boundary.db.TextArrayDb.given
import kernel.boundary.db.UuidArrayDb.given
import util.database.Sql.{rows, streamed, written}
import util.database.StoredValues.{Count, Label, Tag}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import munit.FunSuite

import java.time.Instant

final class ColumnSuite extends FunSuite:
  private val application = Instance.Holder("column-suite")

  private def unreadable(column: String): Left[Problems, Nothing] =
    Left(
      NonEmptyVector.one(
        DatabaseProblem.Unreadable(table = Schema.Table.written("stored"), column = Schema.Column.written(column))
      )
    )

  private def withTable[A](use: Database => A): A =
    TestDatabase.scratch("columns", start = TestDatabase.Start.Empty) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val created = database.transactor.write(
          Right(
            sql"CREATE TABLE stored (id integer PRIMARY KEY, n integer, tags text[], span int8range)".update.written
          )
        )
        assertEquals(created, Right(0))
        use(database)
      }
    }

  private def insert(database: Database, id: Int, count: Int, tags: Vector[Tag]): Unit =
    val written = database.transactor.write(
      Right(sql"INSERT INTO stored VALUES ($id, $count, $tags)".update.written)
    )
    assertEquals(written, Right(1))

  test("a period is stored as an int8range Postgres reads as the same years, and reads back as itself"):
    withTable { database =>
      val bronzeAge = Period.from(Year(-1274L), Year(-1200L)).getOrElse(fail("not a period"))
      val oneYear = Period.from(Year(-1L), Year(-1L)).getOrElse(fail("not a period"))
      val written = database.transactor.write(
        Right(sql"INSERT INTO stored (id, span) VALUES (1, $bronzeAge), (2, $oneYear)".update.written)
      )
      assertEquals(written, Right(2))
      assertEquals(
        database.transactor.read(sql"SELECT span FROM stored ORDER BY id".query[Period].rows),
        Right(Vector(bronzeAge, oneYear))
      )
      assertEquals(
        database.transactor.read(
          sql"SELECT lower(span), upper(span) - 1, span @> -1200::bigint, span @> -1199::bigint FROM stored WHERE id = 1"
            .query[(Long, Long, Boolean, Boolean)]
            .rows
        ),
        Right(Vector((-1274L, -1200L, true, false)))
      )
    }

  test("an empty range stored by hand is unreadable, a year-0 or out-of-bound one awaits the span correction"):
    withTable { database =>
      val written = database.transactor.write(
        Right(
          sql"""INSERT INTO stored (id, span)
                VALUES (1, 'empty'), (2, '[0,3)'), (3, NULL), (4, '[-14000001,-5)'), (5, '[-9,1)')""".update.written
        )
      )
      assertEquals(written, Right(5))
      def span(id: Int) = sql"SELECT span FROM stored WHERE id = $id".query[Period]
      val uncorrected = Left(
        NonEmptyVector.one(
          DatabaseProblem.UncorrectedSpan(
            table = Schema.Table.written("stored"),
            column = Schema.Column.written("span")
          )
        )
      )
      assertEquals(database.transactor.read(span(1).rows), unreadable("span"))
      assertEquals(database.transactor.read(span(2).rows), uncorrected)
      assertEquals(database.transactor.read(span(3).rows), unreadable("span"))
      assertEquals(database.transactor.read(span(4).rows), uncorrected)
      assertEquals(database.transactor.read(span(5).rows), uncorrected)
      assertEquals(
        database.transactor.read(sql"SELECT span FROM stored WHERE id = 3".query[Option[Period]].rows),
        Right(Vector(None))
      )
    }

  test("a constrained column reads the values its newtype admits"):
    withTable { database =>
      insert(database, id = 1, count = 3, tags = Vector(Tag("a")))
      assertEquals(database.transactor.read(sql"SELECT n FROM stored".query[Count].rows), Right(Vector(Count(3))))
    }

  test("a stored value the newtype refuses is the stored-data problem naming table and column, never a default"):
    withTable { database =>
      insert(database, id = 1, count = 0, tags = Vector(Tag("a")))
      assertEquals(database.transactor.read(sql"SELECT n FROM stored".query[Count].rows), unreadable("n"))
      assertEquals(
        database.transactor.read(sql"SELECT n FROM stored".query[Count].streamed(Sql.FetchSize(2))(_.size)),
        unreadable("n")
      )
      assertEquals(
        database.transactor.read(sql"SELECT n FROM stored".query[Option[Count]].rows),
        unreadable("n")
      )
    }

  test("the problem is answered inside a write too, and rolls nothing forward"):
    withTable { database =>
      insert(database, id = 1, count = 0, tags = Vector(Tag("a")))
      val read = database.transactor.write(sql"SELECT n FROM stored FOR UPDATE".query[Count].rows)
      assertEquals(read, unreadable("n"))
    }

  test("text[] crosses as an array, in order, and back"):
    withTable { database =>
      val tags = Vector(Tag("b"), Tag("a"), Tag("b, c"))
      insert(database, id = 1, count = 1, tags = tags)
      assertEquals(database.transactor.read(sql"SELECT tags FROM stored".query[Vector[Tag]].rows), Right(Vector(tags)))
      assertEquals(
        database.transactor.read(sql"SELECT tags FROM stored".query[Vector[Label]].rows),
        Right(Vector(Vector(Label("b"), Label("a"), Label("b, c"))))
      )
      insert(database, id = 2, count = 1, tags = Vector.empty)
      assertEquals(
        database.transactor.read(sql"SELECT tags FROM stored WHERE id = 2".query[Vector[Tag]].rows),
        Right(Vector(Vector.empty))
      )
    }

  test("uuid[] crosses as an array, in order, and back, and a NULL element is refused"):
    withTable { database =>
      final class Stored
      val ids = Vector(2L, 1L, 2L).map(low =>
        Id.v7[Stored](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = low))
      )
      assertEquals(
        database.transactor.read(sql"SELECT $ids::uuid[]".query[Vector[Id[Stored]]].rows),
        Right(Vector(ids))
      )
      assertEquals(
        database.transactor.read(
          sql"SELECT count(*)::int FROM unnest($ids::uuid[]) AS asked(id) WHERE id = ANY($ids::uuid[])".query[Int].rows
        ),
        Right(Vector(3))
      )
      assertEquals(
        database.transactor.read(sql"SELECT ARRAY[NULL]::uuid[]".query[Vector[Id[Stored]]].rows).isLeft,
        true
      )
    }

  test("a text[] element the newtype refuses, a NULL element and a NULL array are refused, an optional NULL is None"):
    withTable { database =>
      val written = database.transactor.write(
        Right(
          sql"""INSERT INTO stored VALUES (1, 1, ARRAY['a', '']), (2, 1, ARRAY['a', NULL]), (3, 1, NULL)""".update.written
        )
      )
      assertEquals(written, Right(3))
      def tags(id: Int) = sql"SELECT tags FROM stored WHERE id = $id".query[Vector[Tag]]
      assertEquals(database.transactor.read(tags(1).rows), unreadable("tags"))
      assertEquals(database.transactor.read(tags(2).rows), unreadable("tags"))
      assertEquals(database.transactor.read(tags(3).rows), unreadable("tags"))
      assertEquals(
        database.transactor.read(sql"SELECT tags FROM stored WHERE id = 3".query[Option[Vector[Tag]]].rows),
        Right(Vector(None))
      )
    }
