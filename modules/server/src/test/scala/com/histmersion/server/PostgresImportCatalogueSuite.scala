package com.histmersion
package server

import domain.catalogue.places.{PictureCatalogueService, PostgresPictureCatalogue}
import domain.library.findings.{FindingSeed, FindingService, PostgresFindingRepository}
import domain.library.sources.{Samples, SourceSeed}
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

final class PostgresImportCatalogueSuite extends ImportCatalogueContract:
  protected def fixture[A](use: ImportCatalogue => A): A =
    TestDatabase.scratch("import_catalogue") { settings =>
      TestDatabase.opened(settings, Instance.Holder("import-catalogue-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val place = ImportCatalogueContract.place
        val finding = ImportCatalogueContract.finding
        val seeded = database.transactor.write {
          val _ = SourceSeed.written(ImportCatalogueContract.library)
          val _ = FindingSeed.written(ImportCatalogueContract.library)
          val _ = sql"""INSERT INTO places (id, label, kind, creator)
            VALUES (${place.id}, ${place.label}, ${place.kind}, '{"kind":"unattributed","surface":"rest"}')""".update.written
          val _ = sql"""INSERT INTO finding_places (place_id, finding_id)
            VALUES (${place.id}, ${finding.id})""".update.written
          Right(())
        }
        assertEquals(seeded, Right(()))
        use(
          ImportCatalogue(
            database.transactor,
            PictureCatalogueService(database.transactor, PostgresPictureCatalogue()),
            FindingService(database.transactor, PostgresFindingRepository(), Samples.stored(database.transactor))
          )
        )
      }
    }
