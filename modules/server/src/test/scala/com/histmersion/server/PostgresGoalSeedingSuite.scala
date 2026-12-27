package com.histmersion
package server

import domain.automation.focus.{FocusService, PostgresFocusRepository}
import domain.automation.goals.{GoalRecordService, GoalService, PostgresGoalRepository}
import domain.automation.managers.{ManagerService, PostgresManagerRepository}
import domain.automation.subjects.{PostgresSubjectRepository, SubjectService}
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.library.acquisition.{
  AttemptService,
  CandidateService,
  PostgresAttemptRepository,
  PostgresCandidateRepository,
  PostgresWorklistRepository,
  WorklistService
}
import domain.library.sources.{PostgresSourceRepository, Samples, Source, SourceService}
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.identity.{Ids, OriginService, PostgresOriginRepository}

import hearth.kindlings.optics.syntax.*

import java.util.Random

import scala.concurrent.duration.Duration

final class PostgresGoalSeedingSuite extends GoalSeedingContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withWorld[A](use: GoalSeedingContract.World => A): A =
    TestDatabase.scratch("goal_seeding") { settings =>
      TestDatabase.opened(settings, Instance.Holder("goal-seeding")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val here = OriginService(database.transactor, PostgresOriginRepository())
          .here()
          .fold(problems => fail(problems.toString), _.id)
        val clock = LeaseServiceContract.moving
        val site = Carried.Site(clock, Ids(clock, Random(71)), here)
        val goals = GoalService(database.transactor, PostgresGoalRepository())
        val queues = QueueService(database.transactor, PostgresQueueRepository(), site)
        val worklist = WorklistService(database.transactor, PostgresWorklistRepository(), clock)
        use(
          GoalSeedingContract.World(
            goals = goals,
            records = GoalRecordService(database.transactor, PostgresGoalRepository(), site),
            focus = FocusService(
              database.transactor,
              database.transactor,
              PostgresFocusRepository(),
              goals,
              queues,
              clock
            ),
            managers =
              ManagerService(database.transactor, PostgresManagerRepository(), ManagerService.Goals.over(goals), clock),
            candidates = CandidateService(database.transactor, PostgresCandidateRepository(), clock),
            sources = SourceService(
              database.transactor,
              PostgresSourceRepository(),
              Samples.site.modify(_.clock).setTo(clock).modify(_.origin).setTo(here),
              Source.Referrer.Registry.none
            ),
            subjects = SubjectService(database.transactor, PostgresSubjectRepository()),
            worklist = worklist,
            attempts = AttemptService(database.transactor, PostgresAttemptRepository(), worklist),
            queues = queues,
            known = GoalSeedingContract.Known.stored,
            clock = clock
          )
        )
      }
    }
