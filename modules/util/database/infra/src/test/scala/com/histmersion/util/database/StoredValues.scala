package com.histmersion.util.database

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive
import io.github.iltotore.iron.constraint.string.Match

object StoredValues:
  type Count = Count.T
  object Count extends Newtype[Int, Positive]

  type Label = Label.T
  object Label extends Newtype[String, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Match["[a-z][a-z, ]*"]]
