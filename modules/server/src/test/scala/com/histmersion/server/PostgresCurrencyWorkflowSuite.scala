package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository}
import domain.automation.goals.{GoalRecordService, GoalService, PostgresGoalRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.library.acquisition.{
  AssessmentService,
  PostgresAssessmentRepository,
  PostgresWorklistRepository,
  WorklistService
}
import domain.library.sources.Samples
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}

import java.util.Random

import scala.concurrent.duration.Duration

final class PostgresCurrencyWorkflowSuite extends CurrencyWorkflowContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withWorld[A](use: CurrencyWorkflowContract.World => A): A =
    TestDatabase.scratch("currency_workflow") { settings =>
      TestDatabase.opened(settings, Instance.Holder("currency-workflow")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val clock = LeaseServiceContract.moving
        val site = Carried.Site(clock, Ids(clock, Random(61)), here)
        use(
          CurrencyWorkflowContract.World(
            storage = RunStorage
              .postgres(database.transactor, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
            sources = Samples.stored(database.transactor),
            assessments = AssessmentService(database.transactor, PostgresAssessmentRepository(), clock),
            goals = GoalService(database.transactor, PostgresGoalRepository()),
            records = GoalRecordService(database.transactor, PostgresGoalRepository(), site),
            queues = QueueService(database.transactor, PostgresQueueRepository(), site),
            worklist = WorklistService(database.transactor, PostgresWorklistRepository(), clock),
            approvals = ApprovalService(database.transactor, database.transactor, PostgresApprovalRepository(), clock),
            transaction = database.transactor,
            clock = clock
          )
        )
      }
    }
