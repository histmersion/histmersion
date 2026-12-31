package com.histmersion
package web.explore.timeline

import api.kernel.time.Year
import api.settings.instance.UiConfig

final case class Interval private (start: Astronomical, end: Astronomical) derives CanEqual:
  def length: Astronomical.Length = start.until(end)

  def last: Astronomical = end.minus(Astronomical.Length.one)

  def from: Year = start.historical

  def to: Year = last.historical

  def at(fraction: Fraction): Astronomical = start.plus(Astronomical.Length.part(fraction = fraction, of = length))

  def place(year: Astronomical): Fraction = start.until(year).share(length)

  def holds(year: Astronomical): Boolean = !year.before(start) && year.before(end)

  def zoomed(zoom: Interval.Zoom, anchor: Fraction, limits: Interval.Limits): Interval =
    val pinned = at(anchor)
    val resized = length.scaled(zoom.factor).atLeast(Astronomical.Length.one)
    val begun = pinned.minus(Astronomical.Length.part(fraction = anchor, of = resized))
    Interval.within(one = begun, other = begun.plus(resized), limits = limits)

  def panned(by: Fraction, limits: Interval.Limits): Interval =
    val shift = Astronomical.Length.part(fraction = by, of = length)
    Interval.within(one = start.plus(shift), other = end.plus(shift), limits = limits)

  def centred(on: Astronomical, limits: Interval.Limits): Interval =
    val begun = on.minus(length.scaled(0.5))
    Interval.within(one = begun, other = begun.plus(length), limits = limits)

  def selected(one: Fraction, other: Fraction, limits: Interval.Limits): Interval =
    Interval.within(one = at(one), other = at(other), limits = limits)

  def stepped(by: Astronomical.Length, limits: Interval.Limits): Option[Interval] =
    val moved = end.plus(by)
    Option.when(!limits.end.before(moved))(
      Interval.within(one = start.plus(by), other = moved, limits = limits)
    )

object Interval:
  final case class Limits private (start: Astronomical, end: Astronomical) derives CanEqual:
    def whole: Interval = Interval(start = start, end = end)

  object Limits:
    def of(earliest: Year, latest: Year): Limits =
      val first = Astronomical.of(earliest).earlier(Astronomical.of(latest))
      val closing = Astronomical.of(earliest).later(Astronomical.of(latest))
      Limits(start = first, end = closing.plus(Astronomical.Length.one))

    def configured(time: UiConfig.Time): Limits = of(earliest = time.min, latest = time.max)

  enum Zoom derives CanEqual:
    case In
    case Out

    def factor: Double = this match
      case In  => 0.5
      case Out => 2.0

  def played(span: Interval, step: Astronomical.Length, at: Option[Interval], limits: Limits): Option[Interval] =
    val begun = at.fold(span.start)(_.start.plus(step))
    Option.when(begun.before(span.end))(
      within(one = begun, other = begun.plus(step).earlier(span.end), limits = limits)
    )

  def within(one: Astronomical, other: Astronomical, limits: Limits): Interval =
    val low = one.earlier(other)
    val high = one.later(other)
    val room = limits.start.until(limits.end)
    val length = low.until(high).atLeast(Astronomical.Length.one).atMost(room)
    val start =
      if low.before(limits.start) then limits.start
      else if limits.end.before(low.plus(length)) then limits.end.minus(length)
      else low
    Interval(start = start, end = start.plus(length))

  def of(from: Option[Year], to: Option[Year], fallback: UiConfig.Time, limits: Limits): Interval =
    val first = Astronomical.of(from.getOrElse(fallback.defaultFrom))
    val last = Astronomical.of(to.getOrElse(fallback.defaultTo))
    within(one = first.earlier(last), other = first.later(last).plus(Astronomical.Length.one), limits = limits)
