package com.histmersion
package kernel.verified.time

import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

final case class YearSpan private (private[kernel] val years: Long):
  require(years >= -11_000_000L && years <= 11_000_000L)

object YearSpan:
  private[kernel] def of(years: Long): Option[YearSpan] = {
    if years >= -11_000_000L && years <= 11_000_000L then Some(new YearSpan(years)) else None[YearSpan]()
  }.ensuring(result =>
    result.isDefined == (years >= -11_000_000L && years <= 11_000_000L) &&
      (result.isEmpty || result.get.years == years)
  )
