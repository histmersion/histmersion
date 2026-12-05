package com.histmersion.domain.library.checks

import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.findings.FindingSeed
import com.histmersion.domain.library.sources.{Samples, SourceSeed, SourceService}
import com.histmersion.util.database.{Instance, TestDatabase}

final class PostgresCheckServiceSuite extends CheckServiceContract:
  protected def withService[A](seeded: LibraryState, budget: Check.Budget)(
      use: (CheckService, SourceService) => A
  ): A =
    TestDatabase.scratch("l1formatchecks") { settings =>
      TestDatabase.opened(settings, Instance.Holder("check-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor
          .write(Right(SourceSeed.written(seeded) + FindingSeed.written(seeded)))
          .getOrElse(fail("the seed was refused"))
        val sources = Samples.stored(database.transactor)
        use(
          CheckService(
            transactor = database.transactor,
            repository = PostgresCheckRepository(),
            site = site(sources, budget)
          ),
          sources
        )
      }
    }
