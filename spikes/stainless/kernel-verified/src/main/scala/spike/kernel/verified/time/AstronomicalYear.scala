package spike.kernel.verified.time

import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

final case class AstronomicalYear private (value: Long):
  require(value >= -999_999L && value <= 1_000_000L)

object AstronomicalYear:
  def isHistorical(year: Long): Boolean = year != 0L && year >= -1_000_000L && year <= 1_000_000L

  def fromHistorical(year: Long): Option[AstronomicalYear] =
    if isHistorical(year) then Some(new AstronomicalYear(if year < 0L then year + 1L else year))
    else None[AstronomicalYear]()
  .ensuring(result =>
    result.isDefined == isHistorical(year) &&
      (result.isEmpty || toHistorical(result.get) == year)
  )

  def toHistorical(year: AstronomicalYear): Long =
    (if year.value <= 0L then year.value - 1L else year.value)
  .ensuring(historical =>
    isHistorical(historical) &&
      (if historical < 0L then historical + 1L else historical) == year.value
  )

  def earlier(a: AstronomicalYear, b: AstronomicalYear): AstronomicalYear =
    (if a.value <= b.value then a else b)
  .ensuring(result => result.value <= a.value && result.value <= b.value)

  def later(a: AstronomicalYear, b: AstronomicalYear): AstronomicalYear =
    (if a.value >= b.value then a else b)
  .ensuring(result => result.value >= a.value && result.value >= b.value)
