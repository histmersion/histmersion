package com.histmersion
package config

import hearth.kindlings.sconfigderivation.ConfigReader
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.AutomationAgents)
final case class RuntimeConfig(
    enabled: RuntimeConfig.Enabled,
    home: RuntimeConfig.Home,
    dataDir: RuntimeConfig.DataDir,
    pgPort: RuntimeConfig.PgPort,
    converterPort: RuntimeConfig.ConverterPort,
    postgres: PgTuning
) derives ConfigReader

object RuntimeConfig:
  type Enabled = Enabled.T
  object Enabled extends Newtype[Boolean, Pure]
  type Home = Home.T
  object Home extends Newtype[String, Pure]
  export InitConfig.DataDir
  type PgPort = PgPort.T
  object PgPort extends Newtype[Int, Pure]
  type ConverterPort = ConverterPort.T
  object ConverterPort extends Newtype[Int, Pure]
