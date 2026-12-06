package com.histmersion.kernel.boundary.json

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive
import java.time.LocalDate

object Specimens:
  type Shelfmark = Shelfmark.T
  object Shelfmark extends Newtype[String, Pure]

  type Catalogued = Catalogued.T
  object Catalogued extends Newtype[LocalDate, Pure]

  type Copies = Copies.T
  object Copies extends Newtype[Long, Positive]
