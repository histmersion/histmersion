package com.histmersion

import io.github.iltotore.iron.RefinedType
import io.github.iltotore.iron.constraint.any.Pure

trait EnumWire[E]:
  self: RefinedType[String, Pure] =>

  def of[V](value: V)(using RefinedType.Mirror[V]): self.T = self(s"$value")
