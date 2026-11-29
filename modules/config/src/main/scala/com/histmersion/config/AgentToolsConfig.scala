package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationAgents)
final case class AgentToolsConfig(
    resultMaxChars: AgentToolsConfig.ResultMaxChars,
    bodyChars: AgentToolsConfig.BodyChars,
    queryMaxRows: AgentToolsConfig.QueryMaxRows
) derives ConfigReader
object AgentToolsConfig:
  type ResultMaxChars = ResultMaxChars.T
  object ResultMaxChars extends Newtype[Int, Pure]
  type BodyChars = BodyChars.T
  object BodyChars extends Newtype[Int, Pure]
  type QueryMaxRows = QueryMaxRows.T
  object QueryMaxRows extends Newtype[Int, Pure]

  val Off: AgentToolsConfig = AgentToolsConfig(ResultMaxChars(0), BodyChars(0), QueryMaxRows(0))
