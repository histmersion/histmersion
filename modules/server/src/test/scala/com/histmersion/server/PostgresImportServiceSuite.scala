package com.histmersion
package server

import domain.media.imports.{ImportService, ImportStore}
import util.database.{Instance, SharedTransactor, TestDatabase}

final class PostgresImportServiceSuite extends ImportServiceContract:
  protected def withService[A](use: (ImportService, SharedTransactor) => A): A =
    TestDatabase.scratch("media_imports", collation = TestDatabase.Collation.Linguistic) { settings =>
      TestDatabase.opened(settings, Instance.Holder("import-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(ImportStore(database.transactor, TestComposition.clock), database.transactor)
      }
    }
