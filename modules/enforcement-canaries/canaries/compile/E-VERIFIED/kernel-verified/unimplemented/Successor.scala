package com.histmersion.kernel.verified.canary

import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  def of(year: BigInt): BigInt = {
    val next: BigInt = ???
    next
  }.ensuring(next => next > year)
