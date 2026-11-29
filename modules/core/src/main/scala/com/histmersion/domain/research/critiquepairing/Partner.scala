package com.histmersion
package domain.research.critiquepairing

import com.histmersion.domain.library.Citekey
import io.github.iltotore.iron.constraint.any.Pure

final case class Partner(citekey: Citekey, names: List[Partner.Names], year: Option[Year])

object Partner:
  type Names = Names.T
  object Names extends Newtype[String, Pure]
