package com.histmersion
package server

import domain.automation.managers.{
  ManagerService,
  PostgresManagerRepository,
  PostgresScheduleRepository,
  Schedules,
  ScheduleService
}
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

import scala.concurrent.duration.Duration

final class PostgresScheduleServiceSuite extends ScheduleServiceContract:
  override def munitTimeout: Duration = Duration(5, "min")

  private def unknown: String = """{"kind": "unknown"}"""

  protected def withSchedules[A](legacy: Vector[Schedules.Legacy])(use: ScheduleServiceContract.World => A): A =
    TestDatabase.scratch("m9_schedules") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-schedules")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val _ = database.transactor.write {
          val _ = sql"""INSERT INTO goals (slug, title, status, creator)
                        VALUES ('hittites', 'Hittites', 'active', $unknown::jsonb),
                               ('luwians', 'Luwians', 'active', $unknown::jsonb)""".update.written
          legacy.foreach { row =>
            val _ = sql"""INSERT INTO goal_schedules (goal_slug, kind, cron, enabled, budget_usd, next_run_at, creator)
                          VALUES (${row.goal}, ${row.sweep.wire}, ${row.cron}, ${row.enabled}, ${row.budget},
                                  ${row.next}, $unknown::jsonb)""".update.written
          }
          Right(())
        }
        val clock = TestComposition.clock
        val managers = ManagerService(
          database.transactor,
          PostgresManagerRepository(),
          KnownGoals.stored(database.transactor),
          clock
        )
        use(
          ScheduleServiceContract.World(
            managers,
            ScheduleService(database.transactor, database.transactor, PostgresScheduleRepository(), managers, clock)
          )
        )
      }
    }
