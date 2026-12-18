package com.histmersion
package domain.automation.agents

final case class AgentRoster(tools: Vector[ToolName], roles: Vector[AgentRole]) derives CanEqual
