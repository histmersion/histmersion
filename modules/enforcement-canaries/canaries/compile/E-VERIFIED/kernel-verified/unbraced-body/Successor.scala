package com.histmersion.kernel.verified.canary

import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  def of(year: BigInt): BigInt =
    (year +
      1).ensuring(next => next > year)
