package com.histmersion.kernel.verified.canary

import stainless.annotation.ignore
import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  @ignore
  def of(year: BigInt): BigInt = {
    year + 1
  }.ensuring(next => next > year)
