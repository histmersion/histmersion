package com.histmersion.kernel.verified.canary

import stainless.lang.BigInt

object Successor:
  def of(year: BigInt): BigInt = year + 1
