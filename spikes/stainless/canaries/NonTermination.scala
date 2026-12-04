package canary

import stainless.lang.StaticChecks.*

object NonTermination:
  def forever(year: BigInt): BigInt =
    if year == 0 then BigInt(0) else forever(year + 1)
  .ensuring(result => result == 0)
