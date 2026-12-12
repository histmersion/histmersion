package com.histmersion.domain.library.canary

final class Totals:
  def of(rows: List[List[Int]]): List[(Int, Int)] =
    rows.map(values => values.foldLeft((0, 0))((sums, value) => (sums._1 + value, sums._2 + 1)))
