package com.histmersion.kernel.boundary.db

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

object Columns:
  type Heading = Heading.T
  object Heading extends Newtype[String, Pure]

  type Position = Position.T
  object Position extends Newtype[Long, Positive]
