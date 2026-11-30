package com.histmersion
package util.storage

import com.histmersion.util.problem.Problem

import com.histmersion.api.given

import java.nio.file.{Path, Paths}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

object SafePath:

  type Base = Base.T
  object Base extends Newtype[String, Pure]:
    extension (base: Base)
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def confine(candidate: Candidate): Either[Problem, Path] =
        val dir = base.value.trim
        val raw = Option(candidate).map(_.value.trim).getOrElse("")
        if raw.isEmpty then Left(Problem.Invalid.Missing.here(Problem.Field("path")))
        else
          val root = Option.when(dir.nonEmpty)(Paths.get(dir).toAbsolutePath.normalize)
          val resolved = Paths.get(raw) match
            case r if r.isAbsolute => r.normalize
            case r                 => root.fold(r)(_.resolve(r)).toAbsolutePath.normalize
          root
            .filter(resolved.startsWith(_))
            .map(_ => resolved)
            .toRight(
              Problem.Io.Wrong(Problem.Io.Path(s"$candidate"), Problem.Io.Kind.Inside(Problem.Io.Path(s"$dir")))
            )

  type Candidate = Candidate.T
  object Candidate extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def within(base: Option[Base], candidate: Path): Boolean =
    base.map(_.value.trim).filter(_.nonEmpty) match
      case None      => true
      case Some(dir) =>
        candidate.toAbsolutePath.normalize.startsWith(Paths.get(dir).toAbsolutePath.normalize)
