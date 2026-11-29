package com.histmersion
package domain.automation.workflows

import com.histmersion.domain.Creator
import sttp.ai.core.agent.AgentTool
import sttp.shared.Identity

trait ToolContribution:
  def name: ToolName
  def agentTool(using Creator.New): AgentTool[Identity, ?]
