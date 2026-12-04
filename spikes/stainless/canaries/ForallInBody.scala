package canary

import stainless.lang.forall
import stainless.lang.StaticChecks.*

object ForallInBody:
  def allPositive(): Boolean =
    forall((year: BigInt) => year * year >= 0)
  .ensuring(result => result)
