package canary

import stainless.lang.decreases
import stainless.lang.StaticChecks.*

object BadDecreases:
  def count(year: BigInt): BigInt =
    decreases(year)
    if year <= 0 then BigInt(0) else count(year + 1)
  .ensuring(result => result == 0)
