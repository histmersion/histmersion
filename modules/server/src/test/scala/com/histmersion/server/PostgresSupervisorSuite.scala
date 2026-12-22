package com.histmersion
package server

import domain.automation.agents.{Lease, LeaseService, PostgresLeaseRepository, RunService}
import domain.automation.managers.{ManagerService, PostgresManagerRepository}
import domain.kernel.entity.IdSource
import util.database.{Instance, TestDatabase}
import util.jobs.{PostgresRunJobRepository, RunJobs}

import scala.concurrent.duration.Duration

final class PostgresSupervisorSuite extends SupervisorContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withEngine[A](use: SupervisorContract.Engine => A): A =
    TestDatabase.scratch("m9_supervisor") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-supervisor")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val clock = TestComposition.clock
        val leases = LeaseService(database.transactor, database.transactor, PostgresLeaseRepository(), clock)
        val lease = leases
          .takeOver(Lease.Name.agents, Lease.Owner("supervisor:1"), Lease.Ttl(300L))
          .getOrElse(fail("the lease"))
        val runs = RunService(
          RunJobs(database.transactor, PostgresRunJobRepository()),
          leases,
          clock,
          IdSource.counting(clock.instant()),
          RunServiceContract.documents
        )
        use(
          SupervisorContract.Engine(
            ManagerService(database.transactor, PostgresManagerRepository(), clock),
            runs,
            leases,
            lease
          )
        )
      }
    }
