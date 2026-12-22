package com.histmersion
package server

import domain.automation.agents.{LeaseService, RunService, StepJournal}
import util.database.{Instance, TestDatabase}

import scala.concurrent.duration.Duration

final class PostgresStepSuite extends RunStorageJsonContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withJournal[A](use: (RunService, LeaseService, StepJournal, LeaseServiceContract.Moving) => A): A =
    TestDatabase.scratch("agent_steps") { settings =>
      TestDatabase.opened(settings, Instance.Holder("agent-steps")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val clock = LeaseServiceContract.moving
        val storage = RunStorage.postgres(
          database.transactor,
          clock,
          RunServiceContract.ids(clock),
          documents = RunServiceContract.documents
        )
        use(storage.runs, storage.leases, storage.journal, clock)
      }
    }
