package com.histmersion.kernel

import io.github.iltotore.iron.constraint.any.{Not, Pure, StrictEqual}
import io.github.iltotore.iron.constraint.string.Match
import java.time.Instant

object Samples:
  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Match["[a-z][a-z0-9_-]*"]]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  type Year = Year.T
  object Year extends Newtype[Int, Not[StrictEqual[0]]]

  type Moment = Moment.T
  object Moment extends Newtype[Instant, Pure]
