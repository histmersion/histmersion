package canary

import stainless.lang.StaticChecks.*

object PredefRequire:
  def checked(year: BigInt): BigInt =
    Predef.require(year != 0)
    year
  .ensuring(result => result != 0)
