package com.histmersion.domain.library.canary

final class Checked:
  def value(raw: Matchable): Int = raw match
    case text: String => text.length
    case _            => 0
