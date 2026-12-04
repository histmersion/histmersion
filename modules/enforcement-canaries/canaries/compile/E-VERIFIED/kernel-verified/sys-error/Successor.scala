package com.histmersion.kernel.verified.canary

import scala.sys.error
import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  def of(year: BigInt): BigInt = {
    if year > 0 then year + 1 else error("no successor")
  }.ensuring(next => next > year)
