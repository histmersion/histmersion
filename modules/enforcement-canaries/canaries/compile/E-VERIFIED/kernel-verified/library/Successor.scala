package com.histmersion.kernel.verified.canary

import stainless.annotation.library
import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  @library
  def of(year: BigInt): BigInt = {
    year + 1
  }.ensuring(next => next > year)
