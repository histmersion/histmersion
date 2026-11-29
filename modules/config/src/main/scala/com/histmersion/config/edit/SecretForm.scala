package com.histmersion
package config.edit

import com.histmersion.util.problem.Problem
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilSettings)
enum SecretForm(val wire: String, val describe: String):
  case Unset extends SecretForm("unset", "not set")

  case Environment extends SecretForm("env", "an environment variable")

  case Vault extends SecretForm("vault", "a password manager's entry")

  case Literal extends SecretForm("value", "the value itself, written in the file")

  case Plain extends SecretForm("plain", "set")

object SecretForm:
  val ValueScheme = "value"
  val EnvScheme = "env"
  private val EnvName = "[A-Za-z_][A-Za-z0-9_]*".r
  private val VaultName = "[a-z0-9][a-z0-9-]*".r

  def of(text: String, rule: SecretRule): SecretForm =
    val t = Option(text).getOrElse("").trim
    if t.isEmpty then Unset
    else if rule == SecretRule.FromEnvironment then Plain
    else reference(t).fold(_ => Plain, identity)

  def reference(text: String): Either[Problem, SecretForm] =
    val t = text.trim
    def not(form: Problem.Invalid.Form) = Left(Problem.Invalid.Reference.here(form))
    t.indexOf(':') match
      case i if i <= 0 => not(Problem.Invalid.Form.Bare)
      case i           =>
        val (scheme, rest) = (t.take(i), t.drop(i + 1).trim)
        scheme match
          case ValueScheme => if rest.isEmpty then not(Problem.Invalid.Form.EmptyValue) else Right(Literal)
          case EnvScheme   =>
            if EnvName.matches(rest) then Right(Environment)
            else not(Problem.Invalid.Form.EnvName(Problem.Raw(s"$rest")))
          case VaultName() =>
            if rest.isEmpty then not(Problem.Invalid.Form.NoEntry(Problem.Raw(s"$scheme"))) else Right(Vault)
          case _ => not(Problem.Invalid.Form.VaultName(Problem.Raw(s"$scheme")))

  def shown(text: String, rule: SecretRule): Option[String] =
    of(text, rule) match
      case Environment | Vault => Some(text.trim)
      case Literal             => Some(s"$ValueScheme:***")
      case _                   => None
