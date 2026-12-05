package com.histmersion.domain.library.sources.stored

import com.augustnagro.magnum.sql
import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.sources.{Samples, SourceSeed}
import com.histmersion.domain.library.sources.stored.SourceRow.Malformed
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{Instance, Sql, TestDatabase}
import com.histmersion.util.database.Sql.written
import munit.FunSuite

final class SourceTablesSuite extends FunSuite:
  private val manual = """{"kind": "manual", "surface": "web"}"""
  private val robot = """{"kind": "robot"}"""

  test("every sources row is read into the model or counted with its reason"):
    TestDatabase.scratch("sourcetables") { settings =>
      TestDatabase.opened(settings, Instance.Holder("source-tables-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val seeded = database.transactor.write(
          Right(
            SourceSeed.written(
              LibraryState(sources = Map(Samples.tell.citekey -> Samples.tell), renamed = Map.empty, bodies = Map.empty)
            ) +
              Vector(
                sql"""INSERT INTO sources (citekey, title, status, creator, origin)
                      VALUES ('Bad Key', 'a citekey with a space', 'current', $manual::jsonb, ${Samples.origin})""".update.written,
                sql"""INSERT INTO sources (citekey, title, status, creator, origin)
                      VALUES ('zqodd2001_status', 'an unknown status', 'Current', $manual::jsonb, ${Samples.origin})""".update.written,
                sql"""INSERT INTO sources (citekey, title, year, creator, origin)
                      VALUES ('zqzero2002_year', 'the year zero', 0, $manual::jsonb, ${Samples.origin})""".update.written,
                sql"""INSERT INTO sources (citekey, title, period, creator, origin)
                      VALUES ('zqopen2003_period', 'an open period', '[-1200,)', $manual::jsonb, ${Samples.origin})""".update.written,
                sql"""INSERT INTO sources (citekey, title, creator, origin)
                      VALUES ('zqrobot2004_creator', 'an unknown creator', $robot::jsonb, ${Samples.origin})""".update.written
              ).sum
          )
        )
        assertEquals(seeded, Right(6))
        assertEquals(
          database.transactor.read(SourceTables().check(Sql.FetchSize(2))),
          Right(
            SourceTables.Report(
              SourceTables.Count(
                read = 1L,
                malformed = Map(
                  Malformed.BadCitekey -> 1L,
                  Malformed.UnknownStatus -> 1L,
                  Malformed.BadYear -> 1L,
                  Malformed.BadPeriod -> 1L,
                  Malformed.UnreadableCreator -> 1L
                )
              )
            )
          )
        )
      }
    }
