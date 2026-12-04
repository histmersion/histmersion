package com.histmersion.kernel.boundary.config

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive

object Settings:
  type Hostname = Hostname.T
  object Hostname extends Newtype[String, Pure]

  type Workers = Workers.T
  object Workers extends Newtype[Long, Positive]
