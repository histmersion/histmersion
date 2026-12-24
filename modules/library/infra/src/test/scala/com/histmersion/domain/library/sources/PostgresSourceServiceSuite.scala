package com.histmersion
package domain.library.sources

import domain.library.LibraryState
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, SourcePlacesLaw, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

final class PostgresSourceServiceSuite extends SourceServiceContract:
  private def application: Instance.Holder = Instance.Holder("source-service-suite")

  protected def withService[A](seeded: LibraryState)(use: SourceService => A): A =
    TestDatabase.scratch("sources", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor.write(Right(SourceSeed.written(seeded))).getOrElse(fail("the seed was refused"))
        SourcePlacesLaw.held(database)(use(Samples.stored(database.transactor)))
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
              Samples.only(Samples.bare)
            ) +
              sql"UPDATE sources SET ocr_markdown = $scan WHERE citekey = ${Samples.bare.citekey}".update.written
          )
        )
        assertEquals(seeded, Right(2))
        assertEquals(
          Samples
            .stored(database.transactor)
            .body(Samples.bare.citekey),
          Right(Body.whole(scan))
        )
      }
    }
