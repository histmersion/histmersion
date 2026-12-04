package com.histmersion.kernel.boundary.dom

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

object Marks:
  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Width = Width.T
  object Width extends Newtype[Long, Positive]
