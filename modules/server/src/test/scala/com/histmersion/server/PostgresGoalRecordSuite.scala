package com.histmersion
package server

import domain.automation.goals.{GoalRecordService, GoalService, PostgresGoalRepository}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}

import java.util.Random

import scala.concurrent.duration.Duration

final class PostgresGoalRecordSuite extends GoalServiceContract:
  import GoalServiceContract.*

  override def munitTimeout: Duration = Duration(5, "min")

  protected def withWorld[A](use: World => A): A =
    TestDatabase.scratch("goal_records") { settings =>
      TestDatabase.opened(settings, Instance.Holder("goal-records")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val site = Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(61)), here)
        use(
          World(
            goals = GoalService(database.transactor, PostgresGoalRepository()),
            records = GoalRecordService(database.transactor, PostgresGoalRepository(), site),
            queues = QueueService(database.transactor, PostgresQueueRepository(), site)
          )
        )
      }
    }
