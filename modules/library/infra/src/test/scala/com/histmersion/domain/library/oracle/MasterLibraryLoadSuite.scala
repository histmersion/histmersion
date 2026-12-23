package com.histmersion
package domain.library.oracle

import domain.library.findings.{Finding, FindingService, PostgresFindingRepository}
import domain.library.findings.stored.FindingTables
import domain.library.oracle.LibraryOracle.Snapshot
import domain.library.sources.Samples
import domain.library.sources.stored.SourceTables
import kernel.Newtype
import util.database.{Instance, Sql, TestDatabase}

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.util.Locale

final class MasterLibraryLoadSuite extends FunSuite:
  private def fixtureFile(fixture: Snapshot): String = s"fixture-${fixture.toString.toLowerCase(Locale.ROOT)}.sql"

  private val stored = """"id": "([^"]+)".*"claim": "([^"]+)".*"period": "\[(-?\d+),(-?\d+)\)"""".r.unanchored

  Snapshot.values.foreach { fixture =>
    test(s"master's ${fixture.toString.toLowerCase(Locale.ROOT)} library loads into next's schema; every source reads"):
      val suite = s"oracle${fixture.toString.toLowerCase(Locale.ROOT)}"
      TestDatabase.scratch(suite) { settings =>
        TestDatabase.opened(settings, Instance.Holder("library-oracle-suite")) { database =>
          val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
          TestDatabase.scripted(suite = suite, script = LibraryOracle.resource(fixtureFile(fixture)))
          assertEquals(
            database.transactor.read(SourceTables().check(Sql.FetchSize(50))),
            Right(SourceTables.Report(SourceTables.Count(read = 5L, malformed = Map.empty)))
          )
          val rows = TestDatabase.contents(settings, Set.empty).getOrElse("findings", Vector.empty)
          assert(rows.nonEmpty)
          assertEquals(
            database.transactor.read(FindingTables().check(Sql.FetchSize(50))),
            Right(FindingTables.Report(FindingTables.Count(read = rows.size.toLong, malformed = Map.empty)))
          )
          val findings = FindingService(
            transactor = database.transactor,
            repository = PostgresFindingRepository(),
            sources = Samples.stored(database.transactor)
          )
          val dated = rows.collect { case stored(id, claim, lower, upper) =>
            (id, claim, lower, (upper.toLong - 1L).toString)
          }
          assert(dated.nonEmpty)
          val read = findings
            .forIds(dated.map((id, _, _, _) => Finding.Id.lift.carried(Text.of(id))))
            .map(
              _.map(found =>
                (
                  Text.raw(found.id),
                  Text.raw(found.claim),
                  found.period.map(_.start.rawValue.toString),
                  found.period.map(_.end.rawValue.toString)
                )
              )
            )
          assertEquals(
            read,
            Right(
              dated
                .sortBy(_._1)
                .map((id, claim, lower, end) => (id, claim, Option(lower), Option(end)))
            )
          )
        }
      }
  }

  private object Text extends Newtype[String, Pure]:
    def of(value: String): T = carry(value)
    def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))
