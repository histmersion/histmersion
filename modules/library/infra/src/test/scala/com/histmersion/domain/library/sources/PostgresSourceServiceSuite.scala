package com.histmersion.domain.library.sources

import com.histmersion.domain.library.LibraryState
import com.histmersion.util.database.{Instance, TestDatabase}

final class PostgresSourceServiceSuite extends SourceServiceContract:
  private def application: Instance.Holder = Instance.Holder("source-service-suite")

  protected def withService[A](seeded: LibraryState)(use: SourceService => A): A =
    TestDatabase.scratch("sources") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor.write(Right(SourceSeed.written(seeded))).getOrElse(fail("the seed was refused"))
        use(SourceService(transactor = database.transactor, repository = PostgresSourceRepository()))
      }
    }
