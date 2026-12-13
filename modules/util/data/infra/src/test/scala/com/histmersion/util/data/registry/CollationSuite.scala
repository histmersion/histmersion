package com.histmersion
package util.data.registry

import kernel.boundary.db.NewtypeDb.given
import kernel.boundary.db.TextArrayDb.given
import util.data.exchange.Entry
import util.database.{Instance, TestDatabase}
import util.database.Sql.rows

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
    TestDatabase.scratch("data_collation") { settings =>
      TestDatabase.opened(settings, Instance.Holder("data-collation")) { database =>
        Vector(input, input.reverse, input.drop(2) ++ input.take(2)).foreach { values =>
          val stored = database.transactor.snapshot(
            sql"""SELECT unnest($values::text[]) AS name ORDER BY name COLLATE "C""".query[Entry.Name].rows
          )
          assertEquals(stored, Right(expected))
          assertEquals(values.sorted(using Entry.Name.codepoint), expected)
        }
      }
    }
