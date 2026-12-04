package canary.verify

import stainless.lang.StaticChecks.*

object Fermat:
  def noCubes(a: BigInt, b: BigInt, c: BigInt): Boolean =
    a <= 0 || b <= 0 || c <= 0 || a * a * a + b * b * b != c * c * c
  .ensuring(result => result)
