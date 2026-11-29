package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.LibraryWorkflows)
final case class AgentEnrichConfig(
    windowChars: AgentEnrichConfig.WindowChars,
    maxWindows: AgentEnrichConfig.MaxWindows,
    headChars: AgentEnrichConfig.HeadChars,
    upstream: AgentEnrichConfig.Upstream,
    guards: AgentEnrichGuardsConfig
) derives ConfigReader

object AgentEnrichConfig:
  type WindowChars = WindowChars.T
  object WindowChars extends Newtype[Int, Pure]
  type MaxWindows = MaxWindows.T
  object MaxWindows extends Newtype[Int, Pure]
  type HeadChars = HeadChars.T
  object HeadChars extends Newtype[Int, Pure]
  type Upstream = Upstream.T
  object Upstream extends Newtype[Boolean, Pure]
