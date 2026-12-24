package com.histmersion
package server

import domain.automation.models.{PlanPool, PlanPoolService, PostgresPlanPoolRepository}
import util.database.{DatabaseProblem, Instance, Schema, TestDatabase}
import util.database.Sql.written

import com.augustnagro.magnum.sql

import scala.concurrent.duration.Duration

final class PostgresPlanPoolSuite extends PlanPoolServiceContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withPools[A](use: PlanPoolService => A): A =
    TestDatabase.scratch("plan_pools") { settings =>
      TestDatabase.opened(settings, Instance.Holder("plan-pools")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(PlanPoolService(database.transactor, PostgresPlanPoolRepository()))
      }
    }

  test("a stored reading whose source word is unknown is unreadable, never read as a default source"):
    TestDatabase.scratch("plan_pools_unreadable") { settings =>
      TestDatabase.opened(settings, Instance.Holder("plan-pools-unreadable")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val seeded = database.transactor.write(
          Right(
            sql"""INSERT INTO plan_quota_readings (pool, limit_id, kind, model, used_pct, rejected, observed_at, source)
                  VALUES ('claude-plan', 'five-hour', 'window', '', 10.0, false, now(), 'zq-word')""".update.written
          )
        )
        assertEquals(seeded, Right(1))
        val pools = PlanPoolService(database.transactor, PostgresPlanPoolRepository())
        assertEquals(
          pools.readings(PlanPool.ClaudePlan).left.map(_.toVector),
          Left(
            Vector(
              DatabaseProblem.Unreadable(
                table = Schema.Table("plan_quota_readings"),
                column = Schema.Column("source")
              )
            )
          )
        )
      }
    }
