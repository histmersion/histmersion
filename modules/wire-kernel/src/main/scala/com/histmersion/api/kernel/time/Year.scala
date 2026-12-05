package com.histmersion.api.kernel.time

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

type Year = Year.T

object Year extends Newtype[Long, Pure]:
  extension (year: Year)
    def reckoned: String =
      val signed = unwrap(year)
      if signed < 0 then s"${(-signed).toString} BCE"
      else if signed == 0 then "1 BCE"
      else s"${signed.toString} CE"

  def span(start: Option[Year], end: Option[Year]): String = (start, end) match
    case (Some(from), Some(to)) => if from == to then from.reckoned else s"${from.reckoned}–${to.reckoned}"
    case _                      => ""
