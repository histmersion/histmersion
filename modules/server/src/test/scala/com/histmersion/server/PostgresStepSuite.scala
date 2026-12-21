package com.histmersion
package server

import domain.automation.agents.{LeaseService, PostgresLeaseRepository, PostgresStepRepository, RunService, StepJournal}
import util.database.{Instance, TestDatabase}
import util.jobs.{PostgresRunJobRepository, RunJobs}

import scala.concurrent.duration.Duration

final class PostgresStepSuite extends StepJournalContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withJournal[A](use: (RunService, LeaseService, StepJournal, LeaseServiceContract.Moving) => A): A =
    TestDatabase.scratch("agent_steps") { settings =>
      TestDatabase.opened(settings, Instance.Holder("agent-steps")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val clock = LeaseServiceContract.moving
        val leases = LeaseService(database.transactor, database.transactor, PostgresLeaseRepository(), clock)
        val jobs = RunJobs(database.transactor, PostgresRunJobRepository())
        val runs = RunService(jobs, leases, clock, RunServiceContract.ids(clock))
        use(runs, leases, StepJournal(database.transactor, PostgresStepRepository(), runs), clock)
      }
    }
