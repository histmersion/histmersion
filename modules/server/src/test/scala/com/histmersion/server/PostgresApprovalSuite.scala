package com.histmersion
package server

import domain.automation.agents.{AgentStateService, PostgresAgentStateRepository}
import domain.automation.approvals.{ApprovalService, PostgresApprovalRepository}
import kernel.boundary.db.NewtypeDb.given
import util.database.{Instance, TestDatabase}
import util.database.Sql.written
import util.database.stored.StoredCreator

import com.augustnagro.magnum.sql

final class PostgresApprovalSuite extends ApprovalServiceContract:
  protected def withWorld[A](use: ApprovalServiceContract.World => A): A =
    TestDatabase.scratch("approvals") { settings =>
      TestDatabase.opened(settings, Instance.Holder("approvals")) { database =>
        val _ = database.migrate().getOrElse(fail("migration"))
        val _ = database.transactor
          .write {
            val _ = sql"""INSERT INTO jobs (id, kind, status, pipeline, creator) VALUES
            (${ApprovalServiceContract.run}, 'agent', 'running', 'plan-goal', ${StoredCreator.written(
                ApprovalServiceContract.creator
              )}::jsonb)""".update.written
            Right(())
          }
          .getOrElse(fail("run fixture"))
        use(
          ApprovalServiceContract.World(
            ApprovalService(
              database.transactor,
              database.transactor,
              PostgresApprovalRepository(),
              ApprovalServiceContract.clock
            ),
            AgentStateService(database.transactor, PostgresAgentStateRepository(), ApprovalServiceContract.clock),
            database.transactor
          )
        )
      }
    }
