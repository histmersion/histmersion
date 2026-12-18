package com.histmersion
package domain.automation.agents.generation

enum ToolStyle derives CanEqual:
  case Claude, Opencode, Bare

  private[generation] def tool(name: String): String = this match
    case Claude   => s"mcp__${ToolStyle.server}__$name"
    case Opencode => s"${ToolStyle.server}_$name"
    case Bare     => name

object ToolStyle:
  private[generation] val server = "histmersion"
