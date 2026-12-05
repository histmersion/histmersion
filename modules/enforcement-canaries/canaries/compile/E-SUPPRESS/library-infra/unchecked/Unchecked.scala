package com.histmersion.domain.library.canary

final class Unchecked:
  def count(value: Matchable): Int = (value: @unchecked) match
    case _: Int => 1
