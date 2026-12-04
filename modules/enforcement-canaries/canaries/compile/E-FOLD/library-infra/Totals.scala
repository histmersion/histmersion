package com.histmersion.domain.library.canary

final class Totals:
  def of(values: List[Int]): (Int, Int) =
    values.foldLeft((0, 0))((sums, value) => (sums._1 + value, sums._2 + 1))
