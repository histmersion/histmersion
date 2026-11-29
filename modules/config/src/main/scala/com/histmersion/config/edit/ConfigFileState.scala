package com.histmersion
package config.edit

import org.ekrich.config.{Config, ConfigOrigin}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilSettings)
final case class ConfigFileState(
    text: Option[ConfigFileState.Text],
    version: FileVersion,
    parsed: Config,
    own: ConfigOrigin => Boolean
):
  def here(o: ConfigOrigin): Boolean = own(o)

  def ownValue(key: SettingKey): Option[SettingValue] =
    ConfigTextEdit.written(parsed, key, here) match
      case Written.Here(v) => SettingValue.fromConfig(v)
      case _               => None

object ConfigFileState:

  type Text = Text.T
  object Text extends Newtype[String, Pure]
