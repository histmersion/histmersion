package com.histmersion.domain.library.canary

import io.github.iltotore.iron.{:|, assume}
import io.github.iltotore.iron.constraint.numeric.Positive

final class Trust:
  def count(value: Int): Int :| Positive = value.assume[Positive]
