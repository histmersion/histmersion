package com.histmersion.kernel.verified.canary

import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  def count(year: BigInt): BigInt = {
    BigInt(List(year).size)
  }.ensuring(size => size == 1)
