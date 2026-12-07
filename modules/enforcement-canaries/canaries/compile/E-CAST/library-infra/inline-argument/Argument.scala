package com.histmersion.domain.library.canary

import org.acme.derivation.Inlined

final class Argument:
  def value(raw: Any): String = Inlined.value(raw.asInstanceOf[String])
