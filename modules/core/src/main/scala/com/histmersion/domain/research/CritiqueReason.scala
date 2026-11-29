package com.histmersion
package domain.research

import com.histmersion.util.problem.Problem
import hearth.kindlings.optics.syntax.*
import com.histmersion.domain.library.Citekey
import com.histmersion.lint.{tolerated, LintRule}

final case class CritiqueReason(
    src: Citekey,
    dst: Citekey,
    reason: Coverage.Rationale,
    by: Option[CritiqueReason.By] = None
):
  def ref: CritiqueRef = CritiqueRef(src, dst)

object CritiqueReason:

  export CritiquePair.Actor as By
  export Coverage.Rationale

  export Coverage.Reason.MaxChars

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def tidy(r: CritiqueReason): Either[Problem, CritiqueReason] =
    val text = Option(r.reason).map(w => s"$w".trim.replaceAll("\\s+", " ")).getOrElse("")
    if text.length > MaxChars then
      Left(
        Problem.Invalid.OutOfRange(
          Problem.TypeName.of(Coverage.Rationale),
          Problem.Raw.of(text.length.toLong),
          Problem.Invalid.Bounds(None, Some(Problem.Raw.of(MaxChars.toLong))),
          Vector(Problem.Field("reason"), Problem.Field(s"${r.ref.wire}"))
        )
      )
    else
      Right(
        r.modify(_.src)
          .setTo(Citekey.assume(r.src.value.trim.toLowerCase(java.util.Locale.ROOT)))
          .modify(_.dst)
          .setTo(Citekey.assume(r.dst.value.trim.toLowerCase(java.util.Locale.ROOT)))
          .modify(_.reason)
          .setTo(Coverage.Rationale(s"$text"))
      )
