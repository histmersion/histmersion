package com.histmersion
package util.storage

import com.histmersion.util.problem.Problem

import com.histmersion.api.given

import java.nio.file.{Path, Paths}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object SafePath:

  type Base = Base.T
  object Base extends Newtype[String, Pure]
  type Candidate = Candidate.T
  object Candidate extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def confine(base: Option[Base], candidate: Candidate): Either[Problem, Path] =
    val root = base.map(_.value.trim).filter(_.nonEmpty)
    val raw = Option(candidate).map(_.value.trim).getOrElse("")
    if raw.isEmpty then Left(Problem.Invalid.Missing.here(Problem.Field("path")))
    else
      root match
        case None      => Right(Paths.get(raw).toAbsolutePath.normalize)
        case Some(dir) =>
          val b = Paths.get(dir).toAbsolutePath.normalize
          val p = Paths.get(raw) match
            case r if r.isAbsolute => r.normalize
            case r                 => b.resolve(r).toAbsolutePath.normalize
          if p.startsWith(b) then Right(p)
          else Left(Problem.Io.Wrong(Problem.Io.Path(s"$candidate"), Problem.Io.Kind.Inside(Problem.Io.Path(s"$dir"))))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def within(base: Option[Base], candidate: Path): Boolean =
    base.map(_.value.trim).filter(_.nonEmpty) match
      case None      => true
      case Some(dir) =>
        candidate.toAbsolutePath.normalize.startsWith(Paths.get(dir).toAbsolutePath.normalize)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def configured(base: Option[Base]): Boolean = base.exists(_.value.trim.nonEmpty)
