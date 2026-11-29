package com.histmersion
package config.edit

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.UtilSettings)
final case class SettingField(
    key: SettingKey,
    kind: SettingKind,
    default: Option[SettingValue],
    doc: SettingField.Doc,
    envVar: Option[SettingField.EnvVar],
    restart: Option[SettingField.Restart],
    secret: SecretRule
):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def section: SettingField.Section = SettingField.Section(key.segments.lift(1).map(_.value).getOrElse(""))

object SettingField:
  type Section = Section.T
  object Section extends Newtype[String, Pure]

  type Doc = Doc.T
  object Doc extends Newtype[String, Pure]
  type EnvVar = EnvVar.T
  object EnvVar extends Newtype[String, Pure]
  type Restart = Restart.T
  object Restart extends Newtype[String, Pure]
