package com.histmersion
package server

import domain.automation.agents.{AgentStateService, PostgresAgentStateRepository}
import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository}
import util.database.{Instance, TestDatabase}

final class PostgresRunApprovalSuite extends RunApprovalContract:
  protected def withWorld[A](use: RunApprovalContract.World => A): A =
    TestDatabase.scratch("run_approvals") { settings =>
      TestDatabase.opened(settings, Instance.Holder("run-approvals")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val clock = LeaseServiceContract.moving
        use(
          RunApprovalContract.World(
            RunStorage
              .postgres(database.transactor, clock, RunServiceContract.ids(clock), RunServiceContract.documents),
            ApprovalService(database.transactor, database.transactor, PostgresApprovalRepository(), clock),
            AgentStateService(database.transactor, PostgresAgentStateRepository(), clock),
            database.transactor,
            clock
          )
        )
      }
    }
