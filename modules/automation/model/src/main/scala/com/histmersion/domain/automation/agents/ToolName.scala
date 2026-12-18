package com.histmersion
package domain.automation.agents

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

type ToolName = ToolName.T
object ToolName extends Newtype[String, Pure]:
  private[automation] def written(raw: String): ToolName = carry(raw)
  extension (name: ToolName) private[automation] def text: String = unwrap(name)
