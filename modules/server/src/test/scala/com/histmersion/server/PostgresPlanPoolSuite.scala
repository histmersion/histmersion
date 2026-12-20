package com.histmersion
package server

import domain.automation.models.{PlanPoolService, PostgresPlanPoolRepository}
import util.database.{Instance, TestDatabase}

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
