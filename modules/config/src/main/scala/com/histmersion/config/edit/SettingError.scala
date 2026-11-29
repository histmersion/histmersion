package com.histmersion
package config.edit

import com.histmersion.util.problem.{Problem, Problems}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.UtilSettings)
enum SettingError:
  case BadKey(why: Problem)
  case UnknownKey(key: SettingKey, closest: List[SettingKey])
  case NotAValue(key: SettingKey)
  case BadValue(key: SettingKey, why: Problem.Config.Fault)
  case WrongKind(key: SettingKey, want: SettingKind, got: SettingKind)

  case CredentialInFile(key: SettingKey, envVar: Option[SettingError.CredentialInFile.EnvVar])
  case NotAReference(key: SettingKey, why: Problem)

  case LiteralNeedsConsent(key: SettingKey)

  case Substitution(key: SettingKey)

  case FromInclude(key: SettingKey, file: SettingError.FromInclude.File)

  case Unreadable(why: Problem)

  case Invalid(why: Problems)

  case Changed(sent: FileVersion, stored: FileVersion)
  case NoFile(why: Problem)
  case Io(why: Problem)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def message: Problems = this match
    case BadKey(why)            => why
    case UnknownKey(k, closest) =>
      Problem.Invalid.Unknown.here(
        Problem.TypeName.of(SettingKey),
        Problem.Raw(s"$k"),
        closest.toVector.map(c => Problem.Raw(s"$c"))
      )
    case NotAValue(k)             => setting(k, Problem.Config.Fault.Block)
    case BadValue(k, why)         => setting(k, why)
    case WrongKind(k, want, got)  => setting(k, Problem.Config.Fault.WrongKind(want.valueKind, got.valueKind))
    case CredentialInFile(k, env) =>
      setting(k, Problem.Config.Fault.Credential(env.map(v => Problem.SettingKey(s"$v"))))
    case NotAReference(k, why)  => why.within(Problem.Field(s"$k"))
    case LiteralNeedsConsent(k) => setting(k, Problem.Config.Fault.Literal)
    case Substitution(k)        => setting(k, Problem.Config.Fault.Substituted)
    case FromInclude(k, file)   => setting(k, Problem.Config.Fault.Included(Problem.Io.Path(s"$file")))
    case Unreadable(why)        => why
    case Invalid(why)           => why
    case Changed(sent, stored)  =>
      Problem.Conflict.Stale(
        Problem.TypeName.of(SettingsFile.Path),
        Problem.Raw("the settings file"),
        Problem.Conflict.Stamp(s"$sent"),
        Problem.Conflict.Stamp(s"$stored")
      )
    case NoFile(why) => why
    case Io(why)     => why

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def setting(key: SettingKey, fault: Problem.Config.Fault): Problem =
    Problem.Config.Setting(Problem.SettingKey(s"$key"), fault)

object SettingError:
  object CredentialInFile:
    export SettingField.EnvVar

  object FromInclude:
    export SettingsFile.Path as File
