package com.histmersion.kernel.verified.canary

import stainless.lang.{choose, BigInt}
import stainless.lang.StaticChecks.*

object Successor:
  def of(year: BigInt): BigInt = {
    val next: BigInt = choose[BigInt]((candidate: BigInt) => candidate > year)
    next
  }.ensuring(next => next > year)
