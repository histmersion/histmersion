package com.histmersion
package config.edit

import com.histmersion.util.problem.{Problem, Problems}
import com.histmersion.config.LoadedConfig
import org.ekrich.config.{Config, ConfigOrigin}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilSettings)
trait SettingsFile:
  def shown: SettingsFile.Shown

  def read(): Either[SettingError, ConfigFileState]

  def replace(text: ConfigFileState.Text, existed: SettingsFile.Existed)(
      check: SettingsFile.Staged => Either[SettingError, Unit]
  ): Either[SettingError, Option[WriteOutcome.Backup]]

object SettingsFile:
  type Existed = Existed.T
  object Existed extends Newtype[Boolean, Pure]
  type Path = Path.T
  object Path extends Newtype[String, Pure]
  type Shown = Shown.T
  object Shown extends Newtype[String, Pure]

  final case class Staged(
      parsed: Either[SettingError, Config],
      own: ConfigOrigin => Boolean,
      load: Config => Either[Problems, LoadedConfig]
  )
