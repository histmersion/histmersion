package com.histmersion
package kernel.verified.time

import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

final case class AstronomicalYear private (private[kernel] val value: Long):
  require(value >= -9_999_999L && value <= 1_000_000L)

object AstronomicalYear:
  final val Earliest = -10_000_000L
  final val Latest = 1_000_000L

  def isHistorical(year: Long): Boolean = {
    year != 0L && year >= Earliest && year <= Latest
  }.ensuring(result => result == (year != 0L && year >= -10_000_000L && year <= 1_000_000L))

  private[kernel] def fromHistorical(year: Long): Option[AstronomicalYear] = {
    if isHistorical(year) then Some(new AstronomicalYear(if year < 0L then year + 1L else year))
    else None[AstronomicalYear]()
  }.ensuring(result =>
    result.isDefined == isHistorical(year) &&
      (result.isEmpty || toHistorical(result.get) == year)
  )

  private[kernel] def toHistorical(year: AstronomicalYear): Long = {
    if year.value <= 0L then year.value - 1L else year.value
  }.ensuring(historical =>
    isHistorical(historical) &&
      (if historical < 0L then historical + 1L else historical) == year.value
  )

  private def astronomical(value: Long): Option[AstronomicalYear] = {
    if value >= -9_999_999L && value <= 1_000_000L then Some(new AstronomicalYear(value)) else None[AstronomicalYear]()
  }.ensuring(result =>
    result.isDefined == (value >= -9_999_999L && value <= 1_000_000L) && (result.isEmpty || result.get.value == value)
  )

  def shift(year: AstronomicalYear, span: YearSpan): Option[AstronomicalYear] = {
    astronomical(year.value + span.years)
  }.ensuring(result =>
    result.isDefined == (year.value + span.years >= -9_999_999L && year.value + span.years <= 1_000_000L) &&
      (result.isEmpty || result.get.value == year.value + span.years)
  )

  def earlier(a: AstronomicalYear, b: AstronomicalYear): AstronomicalYear = {
    if a.value <= b.value then a else b
  }.ensuring(result =>
    result.value <= a.value && result.value <= b.value && (result.value == a.value || result.value == b.value)
  )

  def later(a: AstronomicalYear, b: AstronomicalYear): AstronomicalYear = {
    if a.value >= b.value then a else b
  }.ensuring(result =>
    result.value >= a.value && result.value >= b.value && (result.value == a.value || result.value == b.value)
  )

  def precedes(a: AstronomicalYear, b: AstronomicalYear): Boolean = {
    a.value <= b.value
  }.ensuring(result => result == (toHistorical(a) <= toHistorical(b)))
