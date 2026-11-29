package com.histmersion
package domain.automation.agents

import com.histmersion.server.agents.{Codex, Opencode}

import scala.annotation.tailrec

import scala.compiletime.asMatchable
import scala.jdk.CollectionConverters.*
import com.histmersion.lint.{tolerated, LintRule}

enum ToolStyle:
  case Claude, Opencode, Bare

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def tool(name: ToolUse.Tool): String = this match
    case Claude   => s"mcp__${AgentDefinitions.McpServer}__$name"
    case Opencode => s"${AgentDefinitions.McpServer}_$name"
    case Bare     => name.value
