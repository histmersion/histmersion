package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository}
import domain.automation.managers.{ManagerService, PostgresManagerRepository}
import util.database.{Instance, TestDatabase}

import scala.concurrent.duration.Duration

final class PostgresHintBookSuite extends HintBookContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withBook[A](use: HintBookContract.World => A): A =
    TestDatabase.scratch("m9_hints") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-hints")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val clock = TestComposition.clock
        val managers = ManagerService(
          database.transactor,
          PostgresManagerRepository(),
          KnownGoals.stored(database.transactor),
          clock
        )
        val approvals = ApprovalService(database.transactor, database.transactor, PostgresApprovalRepository(), clock)
        use(
          HintBookContract.World(
            managers,
            approvals,
            HintBookContract.book(managers, approvals, database.transactor),
            database.transactor
          )
        )
      }
    }
