package com.histmersion
package config.edit

import com.histmersion.util.problem.{Problem, Problems}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.UtilSettings)
final case class SettingShown(
    key: SettingKey,
    section: SettingField.Section,
    kind: SettingKind.Wire,
    doc: SettingField.Doc,
    default: Option[SettingValue.Hocon],
    value: Option[SettingValue.Hocon],
    effective: Option[SettingValue.Hocon],
    source: SettingShown.Source,
    envVar: Option[SettingField.EnvVar],
    restart: Option[SettingField.Restart],
    credentialRule: Option[SettingShown.CredentialRule],
    credentialForm: Option[SettingShown.CredentialForm],
    credentialShown: Option[SettingReading.Shown],
    locked: Option[Problems]
)

object SettingShown:
  type Source = Source.T
  object Source extends Newtype[String, Pure]
  type CredentialRule = CredentialRule.T
  object CredentialRule extends Newtype[String, Pure]
  type CredentialForm = CredentialForm.T
  object CredentialForm extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(r: SettingReading): SettingShown =
    val f = r.field
    val secret = r.credential.isDefined
    SettingShown(
      key = f.key,
      section = f.section,
      kind = f.kind.wire,
      doc = f.doc,
      default = Option.unless(secret)(f.default.map(_.hocon)).flatten,
      value = Option.unless(secret)(r.inFile.map(_.hocon)).flatten,
      effective = Option.unless(secret)(r.effective.map(_.hocon)).flatten,
      source = r.source match
        case SettingSource.Default     => Source("default")
        case SettingSource.File        => Source("file")
        case SettingSource.Environment => Source("environment"),
      envVar = f.envVar,
      restart = f.restart,
      credentialRule = r.credential.map(_ =>
        f.secret match
          case SecretRule.FromEnvironment => CredentialRule("environment")
          case _                          => CredentialRule("reference")
      ),
      credentialForm = r.credential.map(c => CredentialForm(c.wire)),
      credentialShown = r.shown,
      locked = r.locked.map(_.message)
    )
