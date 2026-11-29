package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationAgents)
final case class AgentPlanConfig(
    maxSubGoals: AgentPlanConfig.MaxSubGoals,
    maxQueries: AgentPlanConfig.MaxQueries,
    maxWorks: AgentPlanConfig.MaxWorks,
    queryChars: AgentPlanConfig.QueryChars
) derives ConfigReader

object AgentPlanConfig:
  type MaxSubGoals = MaxSubGoals.T
  object MaxSubGoals extends Newtype[Int, Pure]
  type MaxQueries = MaxQueries.T
  object MaxQueries extends Newtype[Int, Pure]
  type MaxWorks = MaxWorks.T
  object MaxWorks extends Newtype[Int, Pure]
  type QueryChars = QueryChars.T
  object QueryChars extends Newtype[Int, Pure]
