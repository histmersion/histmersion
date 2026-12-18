package com.histmersion
package server

import domain.automation.agents.AgentStateService
import util.database.SharedMemory

final class InMemoryAgentStateSuite extends AgentStateServiceContract:
  protected def withStates[A](use: AgentStateService => A): A =
    use(AgentStateService.InMemory(SharedMemory().cell(Map.empty), TestComposition.clock))
