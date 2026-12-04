package com.histmersion.kernel.verified.canary

import stainless.annotation.ghost
import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  @ghost private def twice(year: BigInt): BigInt = year + year

  def of(year: BigInt): BigInt = {
    twice(year) - year + 1
  }.ensuring(next => next > year)
