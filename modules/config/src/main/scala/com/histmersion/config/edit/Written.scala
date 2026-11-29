package com.histmersion
package config.edit

import org.ekrich.config.ConfigValue

import scala.annotation.tailrec
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilSettings)
enum Written:
  case Nowhere
  case Here(value: ConfigValue)
  case Elsewhere(file: Written.Elsewhere.File)

  case Substituted(at: SettingKey)

object Written:
  object Elsewhere:
    export SettingsFile.Path as File
