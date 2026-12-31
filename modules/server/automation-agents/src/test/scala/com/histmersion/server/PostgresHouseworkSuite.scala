package com.histmersion
package server

import domain.automation.autopilot.{AutopilotService, PostgresAutopilotRepository}
import util.database.{Instance, TestDatabase}

import java.time.Clock

import scala.concurrent.duration.Duration

final class PostgresHouseworkSuite extends HouseworkContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withAutopilot[A](clock: Clock)(use: AutopilotService => A): A =
    TestDatabase.scratch("m9_housework") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-housework")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(AutopilotService(database.transactor, PostgresAutopilotRepository(), clock))
      }
    }
