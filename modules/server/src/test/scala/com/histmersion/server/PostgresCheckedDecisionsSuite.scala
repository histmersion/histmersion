package com.histmersion
package server

import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository}
import util.database.{Instance, TestDatabase}

import scala.concurrent.duration.Duration

final class PostgresCheckedDecisionsSuite extends CheckedDecisionsContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withApprovals[A](use: CheckedDecisionsContract.World => A): A =
    TestDatabase.scratch("m9_checked") { settings =>
      TestDatabase.opened(settings, Instance.Holder("m9-checked")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        val approvals = ApprovalService(
          database.transactor,
          database.transactor,
          PostgresApprovalRepository(),
          CheckedDecisionsContract.clock
        )
        use(CheckedDecisionsContract.World(approvals, database.transactor))
      }
    }
