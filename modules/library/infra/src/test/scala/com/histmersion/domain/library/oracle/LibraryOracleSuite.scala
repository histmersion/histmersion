package com.histmersion.domain.library.oracle

import com.histmersion.domain.library.oracle.LibraryOracle.{Planned, Snapshot}
import com.histmersion.domain.library.sources.stored.SourceTables
import com.histmersion.util.database.{Instance, Sql, TestDatabase}
import java.util.Locale
import munit.FunSuite

final class LibraryOracleSuite extends FunSuite:
  private def fixtureFile(fixture: Snapshot): String = s"fixture-${fixture.toString.toLowerCase(Locale.ROOT)}.sql"

  Snapshot.values.foreach { fixture =>
    test(s"master's ${fixture.toString.toLowerCase(Locale.ROOT)} library loads into next's schema; every source reads"):
      val suite = s"oracle${fixture.toString.toLowerCase(Locale.ROOT)}"
      TestDatabase.scratch(suite) { settings =>
        TestDatabase.opened(settings, Instance.Holder("library-oracle-suite")) { database =>
          val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
          TestDatabase.scripted(suite, LibraryOracle.resource(fixtureFile(fixture)))
          assertEquals(
            database.transactor.read(SourceTables().check(Sql.FetchSize(50))),
            Right(SourceTables.Report(SourceTables.Count(read = 5L, malformed = Map.empty)))
          )
        }
      }
  }

  test("every step of master's answers is replayed on a fixture, is a write, or follows one"):
    val planned = LibraryOracle.files.map(file => file -> LibraryOracle.planned(file)).toMap
    def counted(file: String): Map[Planned, Int] = planned(file).groupMapReduce(_._2)(_ => 1)(_ + _)
    assertEquals(
      counted("citations"),
      Map(Planned.Replayed(Snapshot.Crafted) -> 13, Planned.Written -> 1, Planned.Replayed(Snapshot.Resolved) -> 8)
    )
    assertEquals(counted("sources").get(Planned.Replayed(Snapshot.Resolved)), Some(44))
    assertEquals(counted("search").keySet, Set[Planned](Planned.Replayed(Snapshot.Resolved)))

  test("no answer file is replayed yet: each slice that serves its reads removes it from notYet"):
    assertEquals(LibraryOracle.notYet, LibraryOracle.files.toSet)
