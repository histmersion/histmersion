package com.histmersion
package server

import domain.automation.agents.{AgentStateService, PostgresAgentStateRepository}
import util.database.{Instance, TestDatabase}

import scala.concurrent.duration.Duration

final class PostgresAgentStateSuite extends AgentStateServiceContract:
  override def munitTimeout: Duration = Duration(5, "min")

  protected def withStates[A](use: AgentStateService => A): A =
    TestDatabase.scratch("agent_state") { settings =>
      TestDatabase.opened(settings, Instance.Holder("agent-state")) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(AgentStateService(database.transactor, PostgresAgentStateRepository(), TestComposition.clock))
      }
    }
