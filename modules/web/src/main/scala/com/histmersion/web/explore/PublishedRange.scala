package com.histmersion
package web.explore

import api.kernel.time.Year
import api.settings.instance.UiConfig
import kernel.Newtype
import kernel.boundary.dom.DomValue

import io.github.iltotore.iron.constraint.any.Pure

final case class PublishedRange(least: Long, most: Long) derives CanEqual:
  private def width: Double = (most - least).max(1L).toDouble

  def share(year: Long): Double = ((year - least).toDouble / width).max(0.0).min(1.0)

  def at(fraction: Double): Long = least + Math.round(fraction.max(0.0).min(1.0) * width)

  def from(filter: Filter): Long = filter.yearFrom.flatMap(PublishedRange.number).getOrElse(least)

  def to(filter: Filter): Long = filter.yearTo.flatMap(PublishedRange.number).getOrElse(most)

  def year(filter: Filter, side: PublishedRange.End): Long = side match
    case PublishedRange.End.From => from(filter)
    case PublishedRange.End.To   => to(filter)

  def end(filter: Filter, fraction: Double): PublishedRange.End =
    val year = at(fraction)
    if (year - from(filter)).abs <= (year - to(filter)).abs then PublishedRange.End.From else PublishedRange.End.To

  def dragged(filter: Filter, side: PublishedRange.End, fraction: Double): Filter =
    val year = at(fraction)
    side match
      case PublishedRange.End.From =>
        filter.published(start = PublishedRange.year(year.min(to(filter))), end = filter.yearTo)
      case PublishedRange.End.To =>
        filter.published(start = filter.yearFrom, end = PublishedRange.year(year.max(from(filter))))

object PublishedRange:
  enum End derives CanEqual:
    case From, To

  type Share = Share.T
  object Share extends Newtype[Double, Pure]:
    def of(fraction: Double): Share = carry(fraction.max(0.0).min(1.0))

  def of(config: UiConfig): PublishedRange =
    val least = number(config.published.min).getOrElse(0L)
    PublishedRange(least = least, most = number(config.published.max).getOrElse(least).max(least))

  def number(year: Year): Option[Long] = summon[DomValue[Year]].write(year).toLongOption

  def year(number: Long): Option[Year] = summon[DomValue[Year]].read(number.toString).toOption
