package com.histmersion
package util.jobs

import util.database.{Instance, TestDatabase}

final class PostgresRunJobQueriesSuite extends RunJobQueriesContract:
  private def application: Instance.Holder = Instance.Holder("run-job-queries-suite")

  protected def withJobs[A](use: RunJobs => A): A =
    TestDatabase.scratch("run_jobs") { settings =>
      TestDatabase.opened(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(RunJobs(database.transactor, PostgresRunJobRepository()))
      }
    }
