package com.histmersion.kernel.verified.canary

import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  def of(year: BigInt): BigInt = {
    require(year > 0)
    year + 1
  }.ensuring(next => next > year)
