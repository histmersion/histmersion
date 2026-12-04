package canary.verify

import stainless.lang.StaticChecks.*

object Next:
  def next(year: BigInt): BigInt =
    year + 1
  .ensuring(result => result > year + 1)
