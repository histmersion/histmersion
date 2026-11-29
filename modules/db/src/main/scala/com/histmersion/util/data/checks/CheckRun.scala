package com.histmersion
package util.data.checks

import com.augustnagro.magnum.DbCon
import scala.collection.mutable

final class CheckRun:
  private val inputs = mutable.HashMap.empty[CheckInput[?], Any]

  def apply[A](input: CheckInput[A])(using DbCon): A =
    inputs.getOrElseUpdate(input, input.read).asInstanceOf[A]
