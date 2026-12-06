package com.histmersion.web.kernel.canary

import com.raquo.laminar.defs.complex.ComplexHtmlKeys

final class Named(keys: ComplexHtmlKeys):
  def written: String = keys.cls("btn")
