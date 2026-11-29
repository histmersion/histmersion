package com.histmersion
package domain.research

import com.histmersion.domain.library.Citekey
import com.histmersion.domain.Title
import io.github.iltotore.iron.constraint.any.Pure

final case class CritiqueSide(
    citekey: Citekey,
    title: Option[Title] = None,
    year: Option[Year] = None,
    cited: CritiqueSide.Cited = CritiqueSide.Cited.Uncited,
    mentions: CritiqueSide.Mentions = CritiqueSide.Mentions(0)
)

object CritiqueSide:
  enum Cited derives CanEqual:
    case Cited, Uncited
  object Cited:
    extension (cited: Cited) def cited: Boolean = cited == Cited
  type Mentions = Mentions.T
  object Mentions extends Newtype[Int, Pure]
