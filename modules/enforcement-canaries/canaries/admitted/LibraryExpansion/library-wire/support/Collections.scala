package org.acme.derivation

object Collections:
  inline def bounded(size: Int): Int = math.min(size, 2147483647)
