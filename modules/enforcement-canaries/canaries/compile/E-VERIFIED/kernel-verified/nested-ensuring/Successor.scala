package com.histmersion.kernel.verified.canary

import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  def of(year: BigInt): BigInt = {
    val next = year + 1
    next.ensuring(result => result > year)
  }.ensuring(result => result > year)
