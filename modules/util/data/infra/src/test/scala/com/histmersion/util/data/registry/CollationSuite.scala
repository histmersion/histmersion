package com.histmersion
package util.data.registry

import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.exchange.Entry
import util.database.{Instance, TestDatabase}
import util.database.Sql.rows
import util.nonempty.NonEmptyVector

import com.augustnagro.magnum.sql
import munit.FunSuite

final class CollationSuite extends FunSuite:
  test("Postgres C collation and the memory comparator agree for punctuation, case, accents and supplementary Unicode"):
    val input = Vector(
      Entry.Name("entities/𐀀.ndjson"),
      Entry.Name("entities/é.ndjson"),
      Entry.Name("entities/a.ndjson"),
      Entry.Name("entities/!.ndjson"),
      Entry.Name("entities/\uE000.ndjson"),
      Entry.Name("entities/A.ndjson")
    )
    val expected = Vector(input(3), input(5), input(2), input(1), input(4), input(0))
    TestDatabase.scratch("data_collation", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("data-collation")) { database =>
        Vector(input, input.reverse, input.drop(2) ++ input.take(2)).foreach { values =>
          val stored = database.transactor.snapshot(
            sql"""SELECT name FROM unnest($values::text[]) AS entries(name) ORDER BY name COLLATE "C" """
              .query[Entry.Name]
              .rows
          )
          assertEquals(stored, Right(expected))
          assertEquals(values.sorted(using Entry.Name.codepoint), expected)
        }
      }
    }

  test("stage and rank precede the unique entry name under every insertion order"):
    val names = NonEmptyVector.of(
      Entry.Name("entities/𐀀.ndjson"),
      Entry.Name("entities/\uE000.ndjson"),
      Entry.Name("entities/é.ndjson"),
      Entry.Name("entities/a.ndjson"),
      Entry.Name("entities/A.ndjson"),
      Entry.Name("entities/!.ndjson")
    )
    val steps = Vector(
      Entry.Step(Entry.Stage.Derived, Entry.Rank(0)),
      Entry.Step(Entry.Stage.AfterBlobs, Entry.Rank(0)),
      Entry.Step(Entry.Stage.Rows, Entry.Rank(10)),
      Entry.Step(Entry.Stage.Rows, Entry.Rank(0))
    )
    TestDatabase.scratch("data_import_order", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("data-import-order")) { database =>
        Vector(names, names.sorted(using Entry.Name.codepoint), names.sorted(using Entry.Name.codepoint.reverse))
          .foreach { values =>
            val entries = values.map(name => Entry(name, None, None, steps, Vector.empty))
            val registry = Registry
              .from(Vector(Contribution(Contribution.Owner("ordering"), Vector.empty, carried = entries.toVector)))
              .fold(conflict => fail(conflict.toString), identity)
            val selected = entries
              .flatMap(entry =>
                NonEmptyVector
                  .prepend(steps.head, steps.tail)
                  .map(step =>
                    sql"SELECT ${entry.name}::text AS name, ${step.stage.ordinal}::int AS stage, ${step.rank}::int AS rank"
                  )
              )
              .reduceLeft((left, right) => sql"$left UNION ALL $right")
            val stored = database.transactor.snapshot(
              sql"""SELECT name, stage, rank FROM ($selected) AS entries
                    ORDER BY stage, rank, name COLLATE "C" """.query[(Entry.Name, Int, Entry.Rank)].rows
            )
            val expected = registry.importSteps.map(value => (value.entry, value.step.stage.ordinal, value.step.rank))
            assertEquals(stored, Right(expected))
            assertEquals(expected.take(names.length).map(_._1), names.sorted(using Entry.Name.codepoint).toVector)
            assertEquals(expected.distinct.size, names.length * steps.size)
          }
      }
    }
