package com.histmersion.kernel.verified.canary

import stainless.annotation.pure
import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  @pure
  def of(year: BigInt): BigInt = {
    year + 1
  }.ensuring(next => next > year)
