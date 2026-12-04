package com.histmersion.kernel.verified.time

import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

final case class Int8Range private (private[kernel] val lower: Long, private[kernel] val upper: Long):
  require(lower < upper)

object Int8Range:
  def encode(period: Period): Int8Range = {
    new Int8Range(AstronomicalYear.toHistorical(period.start), AstronomicalYear.toHistorical(period.end) + 1L)
  }.ensuring(range =>
    range.lower < range.upper &&
      range.lower == AstronomicalYear.toHistorical(period.start) &&
      range.upper - 1L == AstronomicalYear.toHistorical(period.end)
  )

  private[kernel] def stored(lower: Long, upper: Long): Option[Int8Range] = {
    if lower < upper then Some(new Int8Range(lower, upper)) else None[Int8Range]()
  }.ensuring(result => result.isDefined == (lower < upper))

  def decode(range: Int8Range): Option[Period] = {
    val start = AstronomicalYear.fromHistorical(range.lower)
    val end = AstronomicalYear.fromHistorical(range.upper - 1L)
    if start.isEmpty || end.isEmpty then None[Period]() else Period.from(start = start.get, end = end.get)
  }.ensuring(result =>
    result.isEmpty || (
      AstronomicalYear.toHistorical(result.get.start) == range.lower &&
        AstronomicalYear.toHistorical(result.get.end) == range.upper - 1L
    )
  )

  def upperOf(end: Long): Long = {
    if AstronomicalYear.isHistorical(end) then end + 1L else end
  }.ensuring(upper =>
    (!AstronomicalYear.isHistorical(end) || (upper > end && upper - 1L == end)) &&
      (AstronomicalYear.isHistorical(end) || upper == end)
  )

  def endOf(upper: Long): Long = {
    if upper > AstronomicalYear.Earliest && upper <= AstronomicalYear.Latest + 1L then upper - 1L else 0L
  }.ensuring(end =>
    (end == 0L || end + 1L == upper) &&
      (!AstronomicalYear.isHistorical(end) || upperOf(end) == upper)
  )

  def roundTrips(period: Period): Boolean = {
    val decoded = decode(encode(period))
    decoded.isDefined && decoded.get.start.value == period.start.value && decoded.get.end.value == period.end.value
  }.ensuring(result => result)
