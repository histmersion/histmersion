package com.histmersion.domain.library.oracle

import com.histmersion.domain.library.oracle.LibraryOracle.{Planned, Snapshot}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.{Body, Passages, PostgresSourceRepository, Samples, SourceService}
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
        val sources =
          SourceService(transactor = database.transactor, repository = PostgresSourceRepository(), site = Samples.site)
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

  test("alpha's body slice, passages, the citekeys and the aliases on the fixture are master's answers"):
    TestDatabase.scratch("oraclereads") { settings =>
      TestDatabase.opened(settings, Instance.Holder("library-oracle-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        TestDatabase.scripted("oraclereads", LibraryOracle.resource(fixtureFile(Snapshot.Resolved)))
        val sources =
          SourceService(transactor = database.transactor, repository = PostgresSourceRepository(), site = Samples.site)
        val alpha = Citekey("zqalpha1990_tell")
        val slice = sources.body(alpha).map(_.text.sliced(from = Body.Offset(20), size = Body.Length(60)))
        assertEquals(
          slice.map(found => (found.text, found.next, found.more)),
          Right(
            (
              Body.Text("were raised in the Zq period; the Ḫattuša-style gate faced t"),
              Body.Offset(80),
              Some(Body.Length(175))
            )
          )
        )
        def asked(
            query: Passages.Query,
            form: Passages.Form,
            shown: Option[Passages.Count],
            context: Option[Body.Length]
        ) =
          sources.passages(alpha, Passages.Asked(query = query, form = form, shown = shown, context = context))
        val walls = asked(Passages.Query("walls"), Passages.Form.Literal, shown = None, context = None)
        assertEquals(
          walls.map(found =>
            (found.matches, found.total, found.searched, found.shown.map(passage => (passage.from, passage.spans)))
          ),
          Right(
            (
              Passages.Count(2),
              Passages.Count(1),
              Body.Length(255),
              Vector(
                (
                  Body.Offset(0),
                  Vector(
                    Passages.Span(Body.Offset(4), Body.Offset(9)),
                    Passages.Span(Body.Offset(144), Body.Offset(149))
                  )
                )
              )
            )
          )
        )
        val peoples = asked(
          Passages.Query("sea peoples"),
          Passages.Form.Literal,
          shown = Some(Passages.Count(1)),
          context = Some(Body.Length(12))
        )
        assertEquals(
          peoples.map(_.shown.map(passage => (passage.from, passage.heading, passage.text))),
          Right(
            Vector((Body.Offset(95), Some(Body.Heading("Zqtell > The walls")), Body.Text("The sea peoples came")))
          )
        )
        val named =
          asked(Passages.Query("Zq[a-z]+"), Passages.Form.Pattern, shown = Some(Passages.Count(3)), context = None)
        assertEquals(
          named.map(found => (found.matches, found.counting)),
          Right((Passages.Count(7), Passages.Counting.Complete))
        )
        assertEquals(
          sources.citekeys,
          Right(
            Vector(
              Citekey("zqalpha1990_tell"),
              Citekey("zqbeta2001_cove"),
              Citekey("zqdelta2010_gone"),
              Citekey("zqeps1999_cited"),
              Citekey("zqgamma1975_kings")
            )
          )
        )
        assertEquals(sources.aliases, Right(Vector.empty))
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
