package com.histmersion
package domain.automation.agents

import io.github.iltotore.iron.constraint.any.Pure

final case class ToolUse(tool: ToolUse.Tool, input: ToolUse.Input)

object ToolUse:
  type Tool = Tool.T
  object Tool extends Newtype[String, Pure]
  type Input = Input.T
  object Input extends Newtype[String, Pure]
