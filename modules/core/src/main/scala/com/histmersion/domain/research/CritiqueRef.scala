package com.histmersion
package domain.research

import com.histmersion.util.problem.Problem
import com.histmersion.util.text.LinkSyntax
import com.histmersion.domain.library.Citekey
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final case class CritiqueRef(src: Citekey, dst: Citekey):
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def wire: CritiqueRef.Wire = CritiqueRef.Wire(s"$src>$dst")

  def same(o: CritiqueRef): Boolean = ((src == o.src && dst == o.dst) || (src == o.dst && dst == o.src))

object CritiqueRef:
  type Wire = Wire.T
  object Wire extends Newtype[String, Pure]

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def parse(s: Wire): Either[Problem, CritiqueRef] =
    LinkSyntax.pairKeys(Option((s).value).getOrElse("")) match
      case Some((a, b)) => Right(CritiqueRef(Citekey.assume(a), Citekey.assume(b)))
      case None         =>
        Left(
          Problem.Invalid.Unreadable.here(
            Problem.TypeName.of(Wire),
            Problem.Raw(s"$s"),
            Vector(Problem.Raw("smith1987_dying>frazer1922_golden"))
          )
        )
