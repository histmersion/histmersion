package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.LibraryWorkflows)
final case class LibraryAgentsConfig(
    verify: AgentVerifyConfig,
    enrich: AgentEnrichConfig,
    seed: AgentSeedConfig,
    managers: LibraryManagersConfig
) derives ConfigReader
