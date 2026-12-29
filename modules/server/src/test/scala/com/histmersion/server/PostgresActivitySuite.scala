package com.histmersion
package server

import domain.automation.agents.{LeaseService, PostgresLeaseRepository, RunService}
import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}
import util.jobs.{JobService, PostgresJobRepository, PostgresRunJobRepository, RunJobs}

import java.util.Random

final class PostgresActivitySuite extends ActivityContract:
  protected def withWorld[A](use: ActivityContract.World => A): A =
    TestDatabase.scratch("activity") { settings =>
      TestDatabase.opened(settings, Instance.Holder("activity")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val clock = LeaseServiceContract.moving
        val runJobs = RunJobs(database.transactor, PostgresRunJobRepository())
        use(
          ActivityContract.World(
            jobs = JobService(database.transactor, PostgresJobRepository(), clock, Ids(clock, Random(17))),
            runJobs = runJobs,
            runs = RunService(
              runJobs,
              LeaseService(database.transactor, database.transactor, PostgresLeaseRepository(), clock),
              clock,
              RunServiceContract.ids(clock),
              RunServiceContract.documents
            ),
            queues = QueueService(
              database.transactor,
              PostgresQueueRepository(),
              Carried.Site(clock, Ids(clock, Random(19)), here)
            ),
            approvals = ApprovalService(
              database.transactor,
              database.transactor,
              PostgresApprovalRepository(),
              clock
            ),
            clock = clock
          )
        )
      }
    }
