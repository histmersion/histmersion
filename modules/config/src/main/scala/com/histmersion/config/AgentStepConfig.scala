package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationAgents)
final case class AgentStepConfig(
    maxIterations: AgentStepConfig.MaxIterations,
    maxTokens: AgentStepConfig.MaxTokens,
    maxRetries: AgentStepConfig.MaxRetries
) derives ConfigReader

object AgentStepConfig:
  type MaxIterations = MaxIterations.T
  object MaxIterations extends Newtype[Int, Pure]
  type MaxTokens = MaxTokens.T
  object MaxTokens extends Newtype[Int, Pure]
  type MaxRetries = MaxRetries.T
  object MaxRetries extends Newtype[Int, Pure]
