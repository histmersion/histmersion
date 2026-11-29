package com.histmersion
package domain.automation.agents

import sttp.ai.core.agent.*

import scala.concurrent.duration.*
import io.github.iltotore.iron.constraint.any.Pure

final case class RunScope(run: RunScope.Run, step: RunScope.Step)

object RunScope:
  export RunGrant.Run
  export RunGrant.Step
