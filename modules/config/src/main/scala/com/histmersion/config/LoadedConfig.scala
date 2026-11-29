package com.histmersion
package config

import scala.annotation.tailrec
import org.ekrich.config.{Config, ConfigFactory}

import scala.jdk.CollectionConverters.*
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Config)
final case class LoadedConfig(
    config: AppConfig,
    file: UserConfigFile,
    user: Config = ConfigFactory.empty,
    env: Config = ConfigFactory.empty,
    merged: Config = ConfigFactory.empty
)
