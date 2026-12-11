package com.histmersion
package plugin.api

import scala.language.experimental.safe

final case class Period private (start: Year, end: Year) derives CanEqual

object Period:
  def from(start: Year, end: Year): Either[Plugin.Failure, Period] =
    if start.plain <= end.plain then Right(new Period(start, end))
    else Left(Plugin.Failure.Invalid(Plugin.Failure.Field("period")))

  def point(year: Year): Period = new Period(year, year)
