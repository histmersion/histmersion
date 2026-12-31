package com.histmersion
package server

import domain.automation.agents.{LeaseService, PostgresLeaseRepository, RunService}
import util.database.{Instance, TestDatabase}
import util.jobs.{PostgresRunJobRepository, RunJobs}

import java.time.Clock

import scala.concurrent.duration.Duration

final class PostgresRunPredecessorSuite extends RunPredecessorContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withPrevious[A](use: (RunJobs, RunService, Clock) => A): A =
    TestDatabase.scratch("agent_previous") { settings =>
      TestDatabase.opened(settings, Instance.Holder("agent-previous")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val clock = LeaseServiceContract.moving
        val jobs = RunJobs(database.transactor, PostgresRunJobRepository())
        val leases = LeaseService(database.transactor, database.transactor, PostgresLeaseRepository(), clock)
        use(
          jobs,
          RunService(jobs, leases, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
          clock
        )
      }
    }
