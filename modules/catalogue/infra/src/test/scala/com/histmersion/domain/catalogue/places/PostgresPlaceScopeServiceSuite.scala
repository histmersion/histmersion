package com.histmersion.domain.catalogue.places

import com.histmersion.domain.catalogue.CatalogueState
import com.histmersion.util.database.{Instance, TestDatabase}

final class PostgresPlaceScopeServiceSuite extends PlaceScopeServiceContract:
  private def application: Instance.Holder = Instance.Holder("place-scope-suite")

  protected def withService[A](seeded: CatalogueState)(use: PlaceScopeService => A): A =
    TestDatabase.scratch("placescope") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor.write(Right(PlaceSeed.written(seeded))).getOrElse(fail("the seed was refused"))
        use(PlaceScopeService(transactor = database.transactor, repository = PostgresPlaceScopeRepository()))
      }
    }
