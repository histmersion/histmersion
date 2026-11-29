package com.histmersion
package config.edit

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilSettings)
final case class SettingReading(
    field: SettingField,
    inFile: Option[SettingValue],
    effective: Option[SettingValue],
    source: SettingSource,
    credential: Option[SecretForm],
    shown: Option[SettingReading.Shown],
    locked: Option[SettingError]
)

object SettingReading:
  type Shown = Shown.T
  object Shown extends Newtype[String, Pure]
