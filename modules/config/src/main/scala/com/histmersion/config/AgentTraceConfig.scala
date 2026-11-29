package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationAgents)
final case class AgentTraceConfig(
    maxToolResultChars: AgentTraceConfig.MaxToolResultChars,
    keepMessagesDays: AgentTraceConfig.KeepMessagesDays,
    pruneEveryMinutes: AgentTraceConfig.PruneEveryMinutes
) derives ConfigReader

object AgentTraceConfig:
  type MaxToolResultChars = MaxToolResultChars.T
  object MaxToolResultChars extends Newtype[Int, Pure]
  type KeepMessagesDays = KeepMessagesDays.T
  object KeepMessagesDays extends Newtype[Int, Pure]
  type PruneEveryMinutes = PruneEveryMinutes.T
  object PruneEveryMinutes extends Newtype[Int, Pure]
