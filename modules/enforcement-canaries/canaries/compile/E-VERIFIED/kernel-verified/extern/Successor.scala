package com.histmersion.kernel.verified.canary

import stainless.annotation.extern
import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  @extern
  def of(year: BigInt): BigInt = {
    year + 1
  }.ensuring(next => next > year)
