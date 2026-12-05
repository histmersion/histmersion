package com.histmersion.domain.library.sources

import com.augustnagro.magnum.sql
import com.histmersion.domain.library.LibraryState
import com.histmersion.kernel.boundary.db.NewtypeDb.given
import com.histmersion.util.database.{Instance, TestDatabase}
import com.histmersion.util.database.Sql.written

final class PostgresSourceServiceSuite extends SourceServiceContract:
  private def application: Instance.Holder = Instance.Holder("source-service-suite")

  protected def withService[A](seeded: LibraryState)(use: SourceService => A): A =
    TestDatabase.scratch("sources") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor.write(Right(SourceSeed.written(seeded))).getOrElse(fail("the seed was refused"))
        use(
          SourceService(transactor = database.transactor, repository = PostgresSourceRepository(), site = Samples.site)
        )
      }
    }

  test("a source with no chunks but a stored scan reads the scan as one chunk"):
    val scan = Body.Text("# Scan\n\nThe walls, as scanned.")
    TestDatabase.scratch("sourcescan") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val seeded = database.transactor.write(
          Right(
            SourceSeed.written(
              LibraryState(sources = Map(Samples.bare.citekey -> Samples.bare), renamed = Map.empty, bodies = Map.empty)
            ) +
              sql"UPDATE sources SET ocr_markdown = $scan WHERE citekey = ${Samples.bare.citekey}".update.written
          )
        )
        assertEquals(seeded, Right(2))
        assertEquals(
          SourceService(transactor = database.transactor, repository = PostgresSourceRepository(), site = Samples.site)
            .body(Samples.bare.citekey),
          Right(Body.whole(scan))
        )
      }
    }
