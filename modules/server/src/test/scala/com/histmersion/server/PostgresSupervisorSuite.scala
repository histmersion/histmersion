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
import domain.kernel.creator.Creator
import domain.kernel.entity.IdSource
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.database.Sql.written
import util.database.stored.StoredCreator
import util.identity.Ids
import util.jobs.{PostgresRunJobRepository, RunJobs}

import com.augustnagro.magnum.sql

import java.util.Random

import scala.concurrent.duration.Duration

final class PostgresSupervisorSuite extends LibraryKindsContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withEngine[A](use: SupervisorContract.Engine => A): A =
    TestDatabase.scratch("m9_supervisor") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-supervisor")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor
          .write(
            Right(
              sql"""INSERT INTO goals (slug, title, creator)
                VALUES ('zq-goal', 'Zq goal', ${StoredCreator.written(Creator.unrecorded)}::jsonb),
                       ('zq-gone', 'Zq gone', ${StoredCreator.written(Creator.unrecorded)}::jsonb)""".update.written
            )
          )
          .getOrElse(fail("the goal rows"))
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
        val managers = ManagerService(
          database.transactor,
          PostgresManagerRepository(),
          KnownGoals.stored(database.transactor),
          clock
        )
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
