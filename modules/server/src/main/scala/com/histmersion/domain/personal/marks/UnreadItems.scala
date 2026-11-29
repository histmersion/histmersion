package com.histmersion
package domain.personal.marks

import io.github.iltotore.iron.constraint.any.Pure

final case class UnreadItems(items: List[UnreadItem], total: UnreadItems.Total)

object UnreadItems:
  type Total = Total.T
  object Total extends Newtype[Int, Pure]
