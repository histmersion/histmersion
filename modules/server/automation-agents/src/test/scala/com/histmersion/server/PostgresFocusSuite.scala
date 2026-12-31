package com.histmersion
package server

import domain.automation.focus.{FocusService, PostgresFocusRepository}
import domain.automation.goals.{GoalService, PostgresGoalRepository}
import domain.automation.subjects.Goal
import domain.automation.worklists.{PostgresQueueRepository, QueueService}
import domain.kernel.creator.Creator
import kernel.boundary.db.NewtypeDb.given
import util.data.exchange.Carried
import util.database.{Instance, TestDatabase}
import util.database.Sql.written
import util.database.stored.StoredCreator
import util.identity.Ids

import com.augustnagro.magnum.sql

import java.util.Random

import scala.concurrent.duration.Duration

final class PostgresFocusSuite extends FocusServiceContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withFocus[A](goals: Vector[Goal.Slug])(use: FocusService => A): A =
    TestDatabase.scratch("m9_focus") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-focus")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val creator = StoredCreator.written(Creator.unrecorded)
        val _ = database.transactor
          .write {
            Right(
              goals.map(goal =>
                sql"INSERT INTO goals (slug, title, creator) VALUES ($goal, $goal, $creator::jsonb)".update.written
              )
            )
          }
          .getOrElse(fail("the goal rows"))
        val site = Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(47)), TestComposition.origin)
        use(
          FocusService(
            database.transactor,
            database.transactor,
            PostgresFocusRepository(),
            GoalService(database.transactor, PostgresGoalRepository()),
            QueueService(database.transactor, PostgresQueueRepository(), site),
            TestComposition.clock
          )
        )
      }
    }
