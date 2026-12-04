package com.histmersion.kernel.verified.canary

import stainless.lang.{old, BigInt}
import stainless.lang.StaticChecks.*

object Successor:
  def of(year: BigInt): BigInt = {
    old(year) + 1
  }.ensuring(next => next > year)
