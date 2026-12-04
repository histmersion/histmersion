package com.histmersion.kernel.chimney.wire

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.string.Match

object Wire:
  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Pure]

  type Year = Year.T
  object Year extends Newtype[Int, Pure]

  type Tag = Tag.T
  object Tag extends Newtype[String, Match["[A-Z]+"]]

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  final case class Entry(citekey: Citekey, year: Year)
