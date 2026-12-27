package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository}
import domain.automation.managers.{ManagerService, PostgresManagerRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.kernel.entity.Id
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.identity.{Ids, Origin}

import java.util.{Random, UUID}

import scala.concurrent.duration.Duration

final class PostgresAutopilotWorkSuite extends AutopilotWorkContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withWork[A](use: AutopilotWorkContract.World => A): A =
    TestDatabase.scratch("m9_autopilot_work") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-autopilot-work")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val clock = LeaseServiceContract.moving
        val site = Carried.Site(
          AutopilotWorkContract.clock,
          Ids(AutopilotWorkContract.clock, Random(41)),
          Id.of[Origin](UUID(1L, 9L))
        )
        use(
          AutopilotWorkContract.World(
            ApprovalService(
              database.transactor,
              database.transactor,
              PostgresApprovalRepository(),
              AutopilotWorkContract.clock
            ),
            database.transactor,
            RunStorage
              .postgres(database.transactor, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
            ManagerService(
              database.transactor,
              PostgresManagerRepository(),
              KnownGoals.stored(database.transactor),
              AutopilotWorkContract.clock
            ),
            QueueService(database.transactor, PostgresQueueRepository(), site)
          )
        )
      }
    }
