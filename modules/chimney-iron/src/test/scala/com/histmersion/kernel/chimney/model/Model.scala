package com.histmersion.kernel.chimney.model

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.{Not, StrictEqual}
import io.github.iltotore.iron.constraint.string.Match

object Model:
  type Citekey = Citekey.T
  object Citekey extends Newtype[String, Match["[a-z][a-z0-9_-]*"]]

  type Year = Year.T
  object Year extends Newtype[Int, Not[StrictEqual[0]]]

  type Tag = Tag.T
  object Tag extends Newtype[String, Match["[a-z]+"]]

  final case class Entry(citekey: Citekey, year: Year)
