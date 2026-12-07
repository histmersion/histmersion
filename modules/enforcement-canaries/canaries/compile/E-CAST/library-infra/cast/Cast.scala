package com.histmersion.domain.library.canary

final class Cast:
  def value(raw: Any): String = raw.asInstanceOf[String]
