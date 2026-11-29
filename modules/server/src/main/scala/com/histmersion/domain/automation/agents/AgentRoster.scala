package com.histmersion
package domain.automation.agents

import com.histmersion.domain.automation.workflows.ToolName
import com.histmersion.domain.automation.AgentRole

final case class AgentRoster(tools: List[ToolName], roles: List[AgentRole])

object AgentRoster:
  val none: AgentRoster = AgentRoster(Nil, Nil)
