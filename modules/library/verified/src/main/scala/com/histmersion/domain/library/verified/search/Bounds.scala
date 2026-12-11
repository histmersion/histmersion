package com.histmersion
package domain.library.verified.search

import stainless.annotation.ghost
import stainless.collection.{Cons, List}
import stainless.lang.{None, Option, Some}
import stainless.lang.StaticChecks.*

final case class Bounds(lower: Option[Moment], upper: Option[Moment]):
  private[search] def sameAs(other: Bounds): Boolean =
    Bounds.sameBound(bound = lower, other = other.lower) && Bounds.sameBound(bound = upper, other = other.upper)

object Bounds:
  def open: Bounds = {
    Bounds(lower = None[Moment](), upper = None[Moment]())
  }.ensuring(result => unconstrained(result) && isNormal(result))

  def from(lower: Moment): Bounds = {
    Bounds(lower = Some(lower), upper = None[Moment]())
  }.ensuring(result => isNormal(result) && hasLower(result) && !hasUpper(result))

  def until(upper: Moment): Bounds = {
    Bounds(lower = None[Moment](), upper = Some(upper))
  }.ensuring(result => isNormal(result) && !hasLower(result) && hasUpper(result))

  def between(lower: Moment, upper: Moment): Bounds = {
    Bounds(lower = Some(lower), upper = Some(upper))
  }.ensuring(result => hasLower(result) && hasUpper(result) && isNormal(result) == (lower.year <= upper.year))

  def hasLower(bounds: Bounds): Boolean = {
    bounds.lower.isDefined
  }.ensuring(result => result == bounds.lower.isDefined)

  def hasUpper(bounds: Bounds): Boolean = {
    bounds.upper.isDefined
  }.ensuring(result => result == bounds.upper.isDefined)

  def lowerOr(bounds: Bounds, otherwise: Moment): Moment = {
    bounds.lower match
      case Some(moment) => moment
      case _            => otherwise
  }.ensuring(result => hasLower(bounds) || result.year == otherwise.year)

  def upperOr(bounds: Bounds, otherwise: Moment): Moment = {
    bounds.upper match
      case Some(moment) => moment
      case _            => otherwise
  }.ensuring(result => hasUpper(bounds) || result.year == otherwise.year)

  def normalised(bounds: Bounds): Bounds = {
    if inverted(bounds) then Bounds(lower = bounds.upper, upper = bounds.lower) else bounds
  }.ensuring(result =>
    isNormal(result) && (!isNormal(bounds) || result.sameAs(bounds)) &&
      sameBound(bound = least(result), other = least(bounds)) && sameBound(bound = most(result), other = most(bounds))
  )

  private[search] def isNormal(bounds: Bounds): Boolean = !inverted(bounds)

  private[search] def admits(bounds: Bounds, year: Option[Moment]): Boolean = year match
    case Some(moment) => unconstrained(bounds) || (noLater(least(bounds), moment) && noEarlier(most(bounds), moment))
    case _            => unconstrained(bounds)

  private[search] def meetsAny(bounds: Bounds, intervals: List[Interval]): Boolean =
    unconstrained(bounds) || meetsAnyWithin(least = least(bounds), most = most(bounds), intervals = intervals)

  @ghost private[search] def meetsKept(bounds: Bounds, intervals: List[Interval]): Boolean = {
    withinKept(
      least = least(normalised(bounds)),
      most = most(normalised(bounds)),
      sameLeast = least(bounds),
      sameMost = most(bounds),
      intervals = intervals
    )
  }.ensuring(result => result && meetsAny(normalised(bounds), intervals) == meetsAny(bounds, intervals))

  private def unconstrained(bounds: Bounds): Boolean = bounds.lower.isEmpty && bounds.upper.isEmpty

  private def inverted(bounds: Bounds): Boolean = (bounds.lower, bounds.upper) match
    case (Some(lower), Some(upper)) => upper.year < lower.year
    case _                          => false

  private def least(bounds: Bounds): Option[Moment] = if inverted(bounds) then bounds.upper else bounds.lower

  private def most(bounds: Bounds): Option[Moment] = if inverted(bounds) then bounds.lower else bounds.upper

  private def sameBound(bound: Option[Moment], other: Option[Moment]): Boolean = (bound, other) match
    case (Some(moment), Some(otherMoment)) => moment.year == otherMoment.year
    case _                                 => bound.isEmpty && other.isEmpty

  private def noLater(bound: Option[Moment], moment: Moment): Boolean = bound match
    case Some(least) => least.year <= moment.year
    case _           => true

  private def noEarlier(bound: Option[Moment], moment: Moment): Boolean = bound match
    case Some(most) => moment.year <= most.year
    case _          => true

  private def meetsAnyWithin(least: Option[Moment], most: Option[Moment], intervals: List[Interval]): Boolean =
    intervals match
      case Cons(interval, rest) =>
        (noLater(least, interval.end) && noEarlier(most, interval.start)) ||
        meetsAnyWithin(least = least, most = most, intervals = rest)
      case _ => false

  @ghost private def withinKept(
      least: Option[Moment],
      most: Option[Moment],
      sameLeast: Option[Moment],
      sameMost: Option[Moment],
      intervals: List[Interval]
  ): Boolean = {
    require(sameBound(bound = least, other = sameLeast) && sameBound(bound = most, other = sameMost))
    intervals match
      case Cons(_, rest) =>
        withinKept(least = least, most = most, sameLeast = sameLeast, sameMost = sameMost, intervals = rest)
      case _ => true
  }.ensuring(result =>
    result && meetsAnyWithin(least = least, most = most, intervals = intervals) ==
      meetsAnyWithin(least = sameLeast, most = sameMost, intervals = intervals)
  )
