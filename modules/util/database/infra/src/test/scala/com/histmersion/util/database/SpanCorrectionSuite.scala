package com.histmersion
package util.database

import domain.kernel.time.Period
import kernel.boundary.db.PeriodDb.given
import util.database.SpanCorrection.change
import util.database.Sql.{rows, written}
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import munit.FunSuite

final class SpanCorrectionSuite extends FunSuite:
  private val application = Instance.Holder("span-correction-suite")

  test("a start of 0 becomes 1, an end of 0 becomes -1, a start below -10000000 becomes it; every change is listed"):
    TestDatabase.scratch("span-correction") { settings =>
      TestDatabase.opened(settings, application) { database =>
        assert(database.migrate().isRight)
        val created = database.transactor.write(
          Right(
            sql"""CREATE TABLE spans_probe (id text, part text, period int8range, PRIMARY KEY (id, part))""".update.written
          )
        )
        assertEquals(created, Right(0))
        val inserted = database.transactor.write(
          Right(
            sql"""INSERT INTO spans_probe VALUES
                  ('a', 'x', '[0,5)'), ('b', 'x', '[-30,1)'), ('c', 'x', '[-14000001,-200)'),
                  ('d', 'x', '[-3,7)'), ('e', 'x', '[0,)'), ('f', 'x', '(,1)'), ('g', 'x', NULL)""".update.written
          )
        )
        assertEquals(inserted, Right(7))
        val corrected = database.transactor.write(SpanCorrection.corrected())
        val probe = (Schema.Table.written("spans_probe"), Schema.Column.written("period"))
        assertEquals(corrected.map(_.map(row => (row.table, row.column))), Right(Vector.fill(5)(probe)))
        assertEquals(
          corrected.map(_.map(row => (row.key, row.change))),
          Right(
            Vector(
              (SpanCorrection.Row.Key("a/x"), SpanCorrection.Row.Key("[0,5) -> [1,5)")),
              (SpanCorrection.Row.Key("b/x"), SpanCorrection.Row.Key("[-30,1) -> [-30,0)")),
              (SpanCorrection.Row.Key("c/x"), SpanCorrection.Row.Key("[-14000001,-200) -> [-10000000,-200)")),
              (SpanCorrection.Row.Key("e/x"), SpanCorrection.Row.Key("[0,) -> [1,)")),
              (SpanCorrection.Row.Key("f/x"), SpanCorrection.Row.Key("(,1) -> (,0)"))
            )
          )
        )
        assertEquals(
          database.transactor
            .read(
              sql"SELECT period FROM spans_probe WHERE id IN ('a', 'b', 'c', 'd') ORDER BY id".query[Period].rows
            )
            .map(_.size),
          Right(4)
        )
        assertEquals(database.transactor.write(SpanCorrection.corrected()), Right(Vector.empty))
        assertEquals(database.transactor.read(SpanCorrection.pending()), Right(Vector.empty))
      }
    }

  test("a read-only pass lists what the correction would do; a span it cannot fix refuses every change"):
    TestDatabase.scratch("span-correction-refused") { settings =>
      TestDatabase.opened(settings, application) { database =>
        assert(database.migrate().isRight)
        val inserted = database.transactor.write(
          Right(
            sql"""CREATE TABLE spans_probe (id text PRIMARY KEY, period int8range)""".update.written +
              sql"""INSERT INTO spans_probe VALUES ('a', '[0,5)'), ('b', '[0,1)'), ('c', '[3,9)')""".update.written
          )
        )
        assertEquals(inserted, Right(3))
        val probe = (Schema.Table.written("spans_probe"), Schema.Column.written("period"))
        assertEquals(
          database.transactor
            .read(SpanCorrection.pending())
            .map(_.map(found => (found.table, found.column, found.key, found.before, found.verdict))),
          Right(
            Vector(
              (
                probe._1,
                probe._2,
                SpanCorrection.Row.Key("a"),
                SpanCorrection.Row.Span("[0,5)"),
                SpanCorrection.Verdict.Correctable(SpanCorrection.Row.Span("[1,5)"))
              ),
              (
                probe._1,
                probe._2,
                SpanCorrection.Row.Key("b"),
                SpanCorrection.Row.Span("[0,1)"),
                SpanCorrection.Verdict.Uncorrectable
              )
            )
          )
        )
        assertEquals(
          database.transactor.write(SpanCorrection.corrected()),
          Left(NonEmptyVector.one(DatabaseProblem.UncorrectableSpan(probe._1, probe._2)))
        )
        assertEquals(
          database.transactor.read(sql"SELECT period::text FROM spans_probe ORDER BY id".query[String].rows),
          Right(Vector("[0,5)", "[0,1)", "[3,9)"))
        )
      }
    }
