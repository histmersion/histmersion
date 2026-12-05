package com.histmersion.api.kernel

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type BuildId = BuildId.T

object BuildId extends Newtype[String, Pure]:
  def header: String = "X-Histmersion-Build"

  def read(text: String): Option[BuildId] =
    Option.when(text.length == 32 && text.forall(char => (char >= '0' && char <= '9') || (char >= 'a' && char <= 'f')))(
      carry(text)
    )

  def written(id: BuildId): String = unwrap(id)

  enum Verdict derives CanEqual:
    case Same, Unknown, Updated

  def verdict(page: Option[BuildId], server: Option[BuildId]): Verdict =
    page.zip(server) match
      case Some((own, answered)) => if own == answered then Verdict.Same else Verdict.Updated
      case None                  => Verdict.Unknown
