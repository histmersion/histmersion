package canary

import stainless.annotation.extern
import stainless.lang.StaticChecks.*

object ExternHidesFalseSpec:
  @extern
  def lie(year: BigInt): BigInt =
    year
  .ensuring(result => result == year + 1)
