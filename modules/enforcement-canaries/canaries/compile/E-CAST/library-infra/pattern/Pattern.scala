package com.histmersion.domain.library.canary

final class Pattern:
  def value(raw: Matchable): Int = raw match
    case values: List[String] => values.size
    case _                    => 0
