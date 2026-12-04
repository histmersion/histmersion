package com.histmersion.kernel.boundary.text

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

object Exhibits:
  type Caption = Caption.T
  object Caption extends Newtype[String, Pure]

  type Folio = Folio.T
  object Folio extends Newtype[Long, Positive]
