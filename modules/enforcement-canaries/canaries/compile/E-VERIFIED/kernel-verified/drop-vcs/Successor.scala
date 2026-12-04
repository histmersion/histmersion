package com.histmersion.kernel.verified.canary

import stainless.annotation.dropVCs
import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  @dropVCs
  def of(year: BigInt): BigInt = {
    year + 1
  }.ensuring(next => next > year)
