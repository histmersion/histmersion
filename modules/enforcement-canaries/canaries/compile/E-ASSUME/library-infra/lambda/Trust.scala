package com.histmersion.domain.library.canary

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.numeric.Positive

final class Trust:
  def counts(values: List[Int]): List[Int :| Positive] = values.map(value => value.assume[Positive])
