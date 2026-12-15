package com.histmersion
package kernel.verified.time

import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

final case class Period private (start: AstronomicalYear, end: AstronomicalYear):
  require(start.value <= end.value)

object Period:
  def from(start: AstronomicalYear, end: AstronomicalYear): Option[Period] = {
    if start.value <= end.value then Some(new Period(start, end)) else None[Period]()
  }.ensuring(result =>
    result.isDefined == (start.value <= end.value) &&
      (result.isEmpty || (result.get.start.value == start.value && result.get.end.value == end.value))
  )

  def contains(period: Period, year: AstronomicalYear): Boolean = {
    period.start.value <= year.value && year.value <= period.end.value
  }.ensuring(result => result == (period.start.value <= year.value && year.value <= period.end.value))

  def intersection(a: Period, b: Period): Option[Period] = {
    from(
      start = AstronomicalYear.later(a = a.start, b = b.start),
      end = AstronomicalYear.earlier(a = a.end, b = b.end)
    )
  }.ensuring(result =>
    result.isDefined == (a.start.value <= b.end.value && b.start.value <= a.end.value) &&
      (result.isEmpty || (
        a.start.value <= result.get.start.value && result.get.end.value <= a.end.value &&
          b.start.value <= result.get.start.value && result.get.end.value <= b.end.value
      ))
  )

  def overlaps(a: Period, b: Period): Boolean = {
    a.start.value <= b.end.value && b.start.value <= a.end.value
  }.ensuring(result =>
    result == intersection(a = a, b = b).isDefined &&
      result == (b.start.value <= a.end.value && a.start.value <= b.end.value)
  )

  def shift(period: Period, span: YearSpan): Option[Period] = {
    val start = AstronomicalYear.shift(year = period.start, span = span)
    val end = AstronomicalYear.shift(year = period.end, span = span)
    if start.isEmpty || end.isEmpty then None[Period]() else from(start = start.get, end = end.get)
  }.ensuring(result =>
    result.isDefined == (period.start.value + span.years >= -9_999_999L && period.end.value + span.years <= 1_000_000L) &&
      (result.isEmpty || (
        result.get.start.value == period.start.value + span.years &&
          result.get.end.value == period.end.value + span.years
      ))
  )

  def span(a: Period, b: Period): Period = {
    new Period(
      start = AstronomicalYear.earlier(a = a.start, b = b.start),
      end = AstronomicalYear.later(a = a.end, b = b.end)
    )
  }.ensuring(result =>
    result.start.value <= a.start.value && result.start.value <= b.start.value &&
      result.end.value >= a.end.value && result.end.value >= b.end.value
  )
