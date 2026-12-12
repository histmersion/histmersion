package com.histmersion.domain.library.canary

final class Names:
  def texts(raw: List[String | Null]): List[String] = raw.map(text => text.nn)
