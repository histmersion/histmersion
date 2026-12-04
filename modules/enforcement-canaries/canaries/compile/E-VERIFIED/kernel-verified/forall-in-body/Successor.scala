package com.histmersion.kernel.verified.canary

import stainless.lang.{forall, BigInt}
import stainless.lang.StaticChecks.*

object Successor:
  def total(year: BigInt): Boolean = {
    forall((other: BigInt) => other + 1 > other)
  }.ensuring(result => result)
