package canary.verify

import stainless.lang.StaticChecks.*

object ScalaOption:
  def maybe(year: BigInt): Option[BigInt] = {
    if year == 0 then None else Some(year)
  }.ensuring(result => result.isEmpty == (year == 0))
