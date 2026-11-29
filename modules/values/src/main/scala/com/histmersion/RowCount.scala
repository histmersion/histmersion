package com.histmersion

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

type RowCount = RowCount.T
object RowCount extends Newtype[Int, Pure]:
  def stored[W](wire: W)(using RefinedType.Mirror[W]): RowCount = RowCount(s"$wire".toInt)
