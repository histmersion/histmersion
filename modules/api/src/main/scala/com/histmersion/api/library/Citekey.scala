package com.histmersion
package api.library

import io.github.iltotore.iron.RefinedType

type Citekey = Citekey.T
object Citekey extends Newtype[String, io.github.iltotore.iron.constraint.any.Pure]:
  given Display[T] = Display(_.value)

  def stored[W](wire: W)(using RefinedType.Mirror[W]): Citekey = Citekey(s"$wire")
