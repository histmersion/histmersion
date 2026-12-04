package canary.verify

import stainless.lang.StaticChecks.*

object Pages:
  def total(pages: Int, more: Int): Int = {
    if pages >= 0 && more >= 0 then pages + more else 0
  }.ensuring(result => result >= 0)
