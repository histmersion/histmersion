package com.histmersion.kernel.verified.canary

import stainless.lang.{snapshot, BigInt}
import stainless.lang.StaticChecks.*

object Successor:
  def of(year: BigInt): BigInt = {
    snapshot(year) + 1
  }.ensuring(next => next > year)
