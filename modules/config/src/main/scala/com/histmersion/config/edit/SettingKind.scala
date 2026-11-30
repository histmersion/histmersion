package com.histmersion
package config.edit

import com.histmersion.util.problem.Problem

import org.ekrich.config.{ConfigValue, ConfigValueType}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.UtilSettings)
enum SettingKind(val wire: SettingKind.Wire, val describe: SettingKind.Describe) derives CanEqual:
  case Text extends SettingKind(SettingKind.Wire("text"), SettingKind.Describe("text"))
  case Number extends SettingKind(SettingKind.Wire("number"), SettingKind.Describe("a number"))
  case Flag extends SettingKind(SettingKind.Wire("flag"), SettingKind.Describe("true or false"))
  case Items extends SettingKind(SettingKind.Wire("list"), SettingKind.Describe("a list [ … ]"))

  case Block extends SettingKind(SettingKind.Wire("block"), SettingKind.Describe("a block of settings"))

  case Any extends SettingKind(SettingKind.Wire("any"), SettingKind.Describe("a value"))

@tolerated(LintRule.CanEqualHome, "pending G67 (a foreign type's CanEqual in one file; its users share no module yet)")
object SettingKind:

  given valueTypeEquality: CanEqual[ConfigValueType, ConfigValueType] = CanEqual.derived
  extension (kind: SettingKind)
    def valueKind: Problem.Config.ValueKind = kind match
      case Number => Problem.Config.ValueKind.Number
      case Flag   => Problem.Config.ValueKind.Flag
      case Items  => Problem.Config.ValueKind.List
      case Block  => Problem.Config.ValueKind.Block
      case _      => Problem.Config.ValueKind.Text

  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]
  type Describe = Describe.T
  object Describe extends Newtype[String, Pure]

  def of(v: ConfigValue): SettingKind = v.valueType match
    case ConfigValueType.STRING  => Text
    case ConfigValueType.NUMBER  => Number
    case ConfigValueType.BOOLEAN => Flag
    case ConfigValueType.LIST    => Items
    case ConfigValueType.OBJECT  => Block
    case _                       => Any

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(s: Wire): Option[SettingKind] = values.find(_.wire.value == s.value.trim.toLowerCase(java.util.Locale.ROOT))
