package com.histmersion
package server

import domain.automation.agents.{LeaseService, PostgresLeaseRepository}
import util.database.{Instance, TestDatabase}

import scala.concurrent.duration.Duration

final class PostgresLeaseSuite extends LeaseServiceContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def scheduleSteps: Int = 300

  protected def withLeases[A](use: (LeaseService, LeaseServiceContract.Moving) => A): A =
    TestDatabase.scratch("agent_leases") { settings =>
      TestDatabase.opened(settings, Instance.Holder("agent-leases")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val clock = LeaseServiceContract.moving
        use(LeaseService(database.transactor, database.transactor, PostgresLeaseRepository(), clock), clock)
      }
    }
