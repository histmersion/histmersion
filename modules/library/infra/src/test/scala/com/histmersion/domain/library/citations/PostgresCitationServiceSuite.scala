package com.histmersion.domain.library.citations

import com.histmersion.domain.library.LibraryState
import com.histmersion.domain.library.sources.{PostgresSourceRepository, Samples, SourceSeed, SourceService}
import com.histmersion.util.database.{Instance, TestDatabase}

final class PostgresCitationServiceSuite extends CitationServiceContract:
  protected def withService[A](seeded: LibraryState)(use: CitationService => A): A =
    TestDatabase.scratch("citations") { settings =>
      TestDatabase.opened(settings, Instance.Holder("citation-service-suite")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor.write(Right(SourceSeed.written(seeded))).getOrElse(fail("the seed was refused"))
        val sources =
          SourceService(transactor = database.transactor, repository = PostgresSourceRepository(), site = Samples.site)
        use(
          CitationService(transactor = database.transactor, repository = PostgresEdgeRepository(), site = site(sources))
        )
      }
    }
