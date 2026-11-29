package com.histmersion
package domain.automation.agents

import scala.annotation.tailrec

import scala.compiletime.asMatchable
import scala.jdk.CollectionConverters.*

final case class InteractiveSpec(model: InteractiveSpec.Model, tools: List[InteractiveSpec.Tools])

object InteractiveSpec:
  export AgentsControllers.ModelName as Model
  export ToolUse.Tool as Tools
