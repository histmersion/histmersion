package com.histmersion
package domain.automation.agents.generation

import java.util.Locale

enum AgentRuntime(private[generation] val name: String) derives CanEqual:
  case ClaudeCode extends AgentRuntime("claude-code")
  case Codex extends AgentRuntime("codex")
  case Opencode extends AgentRuntime("opencode")
  case Api extends AgentRuntime("api")
  case Interactive extends AgentRuntime("interactive")

object AgentRuntime:
  def generated: Vector[AgentRuntime] = Vector(ClaudeCode, Codex, Opencode)

  private[generation] def named(name: String): Option[AgentRuntime] =
    values.find(_.name == name.trim.toLowerCase(Locale.ROOT))
