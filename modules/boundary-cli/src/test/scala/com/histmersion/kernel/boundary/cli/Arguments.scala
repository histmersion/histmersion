package com.histmersion.kernel.boundary.cli

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

object Arguments:
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Limit = Limit.T
  object Limit extends Newtype[Long, Positive]
