package com.histmersion
package server

import domain.automation.managers.{ManagerService, PostgresManagerRepository}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.written
import util.database.stored.StoredCreator
import util.jobs.RunJobs

import com.augustnagro.magnum.sql

import java.util.concurrent.atomic.AtomicLong

import scala.concurrent.duration.Duration

final class PostgresSteeringSuite extends SteeringContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withWorld[A](use: SteeringContract.World => A): A =
    TestDatabase.scratch("m9_steering") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-steering")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor
          .write(
            Right(
              sql"""INSERT INTO goals (slug, title, creator)
                VALUES ('rome', 'Rome', ${StoredCreator.written(Creator.unrecorded)}::jsonb)""".update.written
            )
          )
          .getOrElse(fail("the goal row"))
        val runs = AtomicLong(0)
        def started(): Id[RunJobs.Row] =
          val run =
            Id.v7[RunJobs.Row](TestComposition.clock.instant(), Id.Random(high = 7L, low = runs.incrementAndGet()))
          val _ = database.transactor
            .write {
              Right(sql"""INSERT INTO jobs (id, kind, status, creator)
                VALUES ($run, 'agent', 'queued', ${StoredCreator.written(Creator.unrecorded)}::jsonb)""".update.written)
            }
            .getOrElse(fail("the run row"))
          run
        use(
          SteeringContract.World(
            ManagerService(
              database.transactor,
              PostgresManagerRepository(),
              KnownGoals.stored(database.transactor),
              TestComposition.clock
            ),
            database.transactor,
            () => started()
          )
        )
      }
    }
