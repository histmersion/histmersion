package com.histmersion
package domain.library.oracle

import domain.library.oracle.LibraryOracle.Snapshot
import domain.library.sources.stored.SourceTables
import util.database.{Instance, Sql, TestDatabase}

import munit.FunSuite

import java.util.Locale

final class MasterLibraryLoadSuite extends FunSuite:
  private def fixtureFile(fixture: Snapshot): String = s"fixture-${fixture.toString.toLowerCase(Locale.ROOT)}.sql"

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
        }
      }
  }
