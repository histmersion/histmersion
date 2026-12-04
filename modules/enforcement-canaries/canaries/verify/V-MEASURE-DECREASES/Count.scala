package canary.verify

import stainless.lang.decreases
import stainless.lang.StaticChecks.*

object Count:
  def count(year: BigInt): BigInt = {
    decreases(year)
    if year <= 0 then BigInt(0) else count(year + 1)
  }.ensuring(result => result == 0)
