package com.histmersion.util.jobs

import com.histmersion.domain.kernel.entity.IdSource
import com.histmersion.util.database.{Database, Instance, TestDatabase}
import java.time.Clock

final class PostgresJobServiceSuite extends JobServiceContract:
  private def application: Instance.Holder = Instance.Holder("job-service-suite")

  protected def withService[A](clock: Clock, ids: IdSource)(use: JobService => A): A =
    TestDatabase.scratch("jobs") { settings =>
      Database.open(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(
          JobService(
            transactor = database.transactor,
            repository = PostgresJobRepository(),
            clock = clock,
            ids = ids
          )
        )
      }
    }
