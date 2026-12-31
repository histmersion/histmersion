package com.histmersion.util.jobs

import com.histmersion.domain.kernel.entity.IdSource
import com.histmersion.util.database.{Instance, TestDatabase}
import munit.AnyFixture

import java.time.Clock

final class PostgresJobServiceSuite private (application: Instance.Holder, database: TestDatabase.Shared)
    extends JobServiceContract:
  def this(application: Instance.Holder) = this(application, TestDatabase.Shared("jobs", application))

  def this() = this(Instance.Holder("job-service-suite"))

  override def munitFixtures: Seq[AnyFixture[?]] = Seq(database)

  protected def withService[A](clock: Clock, ids: IdSource)(use: JobService => A): A =
    TestDatabase.opened(database.emptied(Vector("jobs")), application) { opened =>
      use(
        JobService(
          transactor = opened.transactor,
          repository = PostgresJobRepository(),
          clock = clock,
          ids = ids
        )
      )
    }
