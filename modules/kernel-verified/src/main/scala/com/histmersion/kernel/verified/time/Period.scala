package com.histmersion.kernel.verified.time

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
    from(AstronomicalYear.later(a.start, b.start), AstronomicalYear.earlier(a.end, b.end))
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
    result == intersection(a, b).isDefined &&
      result == (b.start.value <= a.end.value && a.start.value <= b.end.value)
  )

  def span(a: Period, b: Period): Period = {
    new Period(AstronomicalYear.earlier(a.start, b.start), AstronomicalYear.later(a.end, b.end))
  }.ensuring(result =>
    result.start.value <= a.start.value && result.start.value <= b.start.value &&
      result.end.value >= a.end.value && result.end.value >= b.end.value
  )
