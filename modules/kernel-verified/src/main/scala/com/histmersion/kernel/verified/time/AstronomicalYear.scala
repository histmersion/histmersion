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

  private[kernel] def fromCalibratedBeforePresent(years: Long): Option[AstronomicalYear] = {
    if years >= -998_050L && years <= 10_001_949L then Some(new AstronomicalYear(1950L - years))
    else None[AstronomicalYear]()
  }.ensuring(result =>
    result.isDefined == (years >= -998_050L && years <= 10_001_949L) &&
      (result.isEmpty || result.get.value + years == 1950L)
  )

  def calibratedBeforePresent(years: Long): Long = {
    val year = fromCalibratedBeforePresent(years)
    if year.isDefined then toHistorical(year.get) else 0L
  }.ensuring(historical =>
    (historical != 0L) == (years >= -998_050L && years <= 10_001_949L) &&
      (historical == 0L || isHistorical(historical)) &&
      (historical == 0L || (if historical < 0L then historical + 1L else historical) + years == 1950L)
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
