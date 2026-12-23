package com.histmersion
package server

import domain.automation.agents.{Lease, LeaseService, PostgresLeaseRepository, RunService}
import domain.automation.managers.{
  ManagerService,
  PostgresManagerRepository,
  PostgresScheduleRepository,
  ScheduleService
}
import domain.automation.scheduler.{PostgresSchedulerRepository, SchedulerService}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.kernel.entity.IdSource
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.identity.Ids
import util.jobs.{PostgresRunJobRepository, RunJobs}

import java.util.Random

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
        val managers = ManagerService(database.transactor, PostgresManagerRepository(), clock)
        use(
          SupervisorContract.Engine(
            managers,
            runs,
            leases,
            lease,
            ScheduleService(database.transactor, database.transactor, PostgresScheduleRepository(), managers, clock),
            QueueService(
              database.transactor,
              PostgresQueueRepository(),
              Carried.Site(clock, Ids(clock, Random(61)), TestComposition.origin)
            ),
            SchedulerService.store(database.transactor, PostgresSchedulerRepository(), clock)
          )
        )
      }
    }
