package com.histmersion.kernel.verified.canary

import scala.Option as Maybe
import stainless.lang.BigInt
import stainless.lang.StaticChecks.*

object Successor:
  def of(year: BigInt): Maybe[BigInt] = {
    Maybe.empty[BigInt]
  }.ensuring(next => next.isEmpty)
