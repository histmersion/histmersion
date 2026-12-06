package com.histmersion.domain.library.oracle

import com.histmersion.domain.library.oracle.LibraryOracle.{Planned, Snapshot}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.{Body, PostgresSourceRepository, SourceService}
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

  test("alpha's contents on the fixture are master's: three headings, their first chunk and characters"):
    TestDatabase.scratch("oraclebody") { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-oracle-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted("oraclebody", LibraryOracle.resource(fixtureFile(Snapshot.Resolved)))
        val sources = SourceService(transactor = database.transactor, repository = PostgresSourceRepository())
        assertEquals(
          sources.body(Citekey("zqalpha1990_tell")).map(_.toc),
          Right(
            Vector(
              Body.Entry(Body.Heading("Zqtell > The walls"), Body.Chunk.Ord(0), Body.Chars(165)),
              Body.Entry(Body.Heading("Zqtell > The harbour"), Body.Chunk.Ord(1), Body.Chars(52)),
              Body.Entry(Body.Heading("Zqtell > References"), Body.Chunk.Ord(2), Body.Chars(34))
            )
          )
        )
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
