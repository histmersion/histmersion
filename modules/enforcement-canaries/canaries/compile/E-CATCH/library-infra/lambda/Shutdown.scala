package com.histmersion.domain.library.canary

import scala.util.control.NonFatal

final class Shutdown:
  def shares(divisors: List[Int]): List[Int] = divisors.map(divisor =>
    try 12 / divisor
    catch
      case NonFatal(_)  => 0
      case _: Throwable => 0
  )
