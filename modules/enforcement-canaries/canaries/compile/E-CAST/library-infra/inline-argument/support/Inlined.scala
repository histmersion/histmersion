package org.acme.derivation

object Inlined:
  inline def value[A](inline raw: A): A = raw
