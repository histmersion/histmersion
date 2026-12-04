package canary.verify

import stainless.lang.StaticChecks.*

object Impossible:
  private def impossible(year: BigInt): BigInt = {
    require(year > 0 && year < 0)
    year
  }.ensuring(result => result == 42)
