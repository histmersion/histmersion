package com.histmersion.domain.library.canary

final class Firsts:
  def first(rows: List[List[Int]]): List[Int] = rows.map(values => values.head)
