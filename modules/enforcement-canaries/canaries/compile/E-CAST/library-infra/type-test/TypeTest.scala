package com.histmersion.domain.library.canary

final class TypeTest:
  def value(raw: Any): Boolean = raw.isInstanceOf[String]
