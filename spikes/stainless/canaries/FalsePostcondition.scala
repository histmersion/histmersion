package canary

import stainless.lang.StaticChecks.*

object FalsePostcondition:
  def next(year: BigInt): BigInt =
    year + 1
  .ensuring(result => result > year + 1)
