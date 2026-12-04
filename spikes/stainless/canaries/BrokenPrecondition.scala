package canary

import stainless.lang.StaticChecks.*

object BrokenPrecondition:
  private def positive(year: BigInt): BigInt =
    require(year > 0)
    year
  .ensuring(result => result > 0)

  def caller(): BigInt =
    positive(0)
  .ensuring(result => result > 0)
