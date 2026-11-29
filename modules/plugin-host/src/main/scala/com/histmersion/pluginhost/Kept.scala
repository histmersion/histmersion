package com.histmersion
package pluginhost

import io.github.iltotore.iron.constraint.any.Pure

final case class Kept[A](record: A, warnings: List[Kept.Warnings])

object Kept:
  type Warnings = Warnings.T
  object Warnings extends Newtype[String, Pure]
