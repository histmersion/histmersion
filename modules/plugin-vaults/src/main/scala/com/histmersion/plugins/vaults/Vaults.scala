package com.histmersion
package plugins.vaults
import com.histmersion.util.problem.{External, Problem, Problems}
import Subprocess.{code, firstLine}

import scala.annotation.tailrec
import com.histmersion.plugin.*
import com.histmersion.plugin.Plugin.Config.given

import scala.concurrent.duration.*
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.plugin.Secret
import com.histmersion.plugin.Plugin
import com.histmersion.lint.{tolerated, LintRule}

object Vaults:
  export BitwardenConfig.Field
  type Operation = Operation.T
  object Operation extends Newtype[String, Pure]
  type Path = Path.T
  object Path extends Newtype[String, Pure]

  val Version = "0.1.0"

  private[vaults] def timeout(seconds: Int): FiniteDuration = seconds.max(1).seconds

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def entryAndField(ref: Secret.Vault.ResolveRef, dflt: Field): (KeePassXcSession.Entry, Field) =
    ref.value.lastIndexOf('#') match
      case -1 => (KeePassXcSession.Entry(ref.value.trim), dflt)
      case i  =>
        (
          KeePassXcSession.Entry(ref.value.take(i).trim),
          Option(ref.value.drop(i + 1).trim).filter(_.nonEmpty).fold(dflt)(f => Field(f))
        )

  private[vaults] def optional(
      s: Option[Secret],
      ctx: Plugin.Context
  ): Either[Problems, Option[Secret.Resolved]] =
    s.fold[Either[Problems, Option[Secret.Resolved]]](Right(None))(secret => ctx.secret(secret).map(Some(_)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private[vaults] def expand(p: Path, home: Option[EnvVar.Value]): Path =
    home.filter(_ => p == Path("~") || p.value.startsWith("~/")).fold(p)(h => Path(h.value + p.value.drop(1)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private[vaults] def answer(
      vault: Secret.Vault.Name,
      ref: Secret.Vault.ResolveRef,
      r: Either[Problem, Subprocess.Result],
      classify: String => Option[Problem]
  ): Either[Problems, Secret.Resolved] =
    r.flatMap { res =>
      if res.exit.value == 0 then
        val v = Subprocess.value(res.out).value
        if v.isEmpty then Left(vault.failed(Problem.Plugin.Retrieval.Blank(Problem.Raw(s"$ref"))))
        else Right(Secret.Resolved(v))
      else
        val low = res.err.value.toLowerCase(java.util.Locale.ROOT)
        Left(
          classify(low).getOrElse(
            vault.failed(Problem.Plugin.Retrieval.Unread(Problem.Raw(s"$ref"), res.exit.code, res.err.firstLine))
          )
        )
    }

  extension (vault: Secret.Vault.Name)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private[vaults] def failed(failure: Problem.Plugin.Retrieval): Problem =
      Problem.Plugin.Vault(Problem.Plugin.Id(s"$vault"), failure)

    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    private[vaults] def said(claim: Problem.Plugin.Claim, words: String): Problem =
      Problem.Plugin.Said(Problem.Plugin.Id(s"$vault"), claim, External.PluginSaid.of(words))
