package com.histmersion
package domain.automation.agents

import com.histmersion.server.agents.{ClaudeCode, Codex, Opencode}

import scala.annotation.tailrec

import scala.compiletime.asMatchable
import scala.jdk.CollectionConverters.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

enum AgentRuntime(val wire: AgentRuntime.Wire):
  case ClaudeCode extends AgentRuntime(AgentRuntime.Wire("claude-code"))
  case Codex extends AgentRuntime(AgentRuntime.Wire("codex"))
  case Opencode extends AgentRuntime(AgentRuntime.Wire("opencode"))
  case Api extends AgentRuntime(AgentRuntime.Wire("api"))
  case Interactive extends AgentRuntime(AgentRuntime.Wire("interactive"))

  def style: ToolStyle = this match
    case ClaudeCode | Interactive => ToolStyle.Claude
    case Opencode                 => ToolStyle.Opencode
    case Codex | Api              => ToolStyle.Bare

object AgentRuntime:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(s: Wire): Option[AgentRuntime] =
    values.find(_.wire.value == s.value.trim.toLowerCase(java.util.Locale.ROOT))

  val Generated: List[AgentRuntime] = List(ClaudeCode, Codex, Opencode)
