package com.histmersion

import io.github.iltotore.iron.RefinedType
import io.github.iltotore.iron.constraint.any.Pure

trait CountOf:
  self: RefinedType[Int, Pure] =>

  def of(items: Iterable[?]): self.T = self(items.size)
