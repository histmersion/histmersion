package com.histmersion.domain.library.canary

final class Unchecked:
  def count(values: Option[Matchable]): Option[Int] = values.map(value =>
    (value: @unchecked) match
      case _: Int => 1
  )
