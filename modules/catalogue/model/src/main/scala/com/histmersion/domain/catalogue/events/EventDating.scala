package com.histmersion
package domain.catalogue.events

import domain.kernel.problem.Problems
import domain.kernel.time.Year
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

object EventDating:
  final case class Limits(present: Year, floor: Option[Year])

  final case class Bound(lo: Year, hi: Year)

  def derive(record: Event.CatalogueRecord, limits: Limits): Either[Problems, Event.CatalogueRecord] =
    val span = record.timeSpan
    val undated = Vector(span.notBefore, span.beginBy, span.endFrom, span.notAfter).forall(_.isEmpty)
    val stated: Either[Problems, Event.TimeSpan] = record.central.filter(_ => undated) match
      case None          => Right(span)
      case Some(central) => year(central, record.plusMinus).map(bound => spanOf(start = Some(bound), end = None))
    stated.map(found => record.modify(_.timeSpan).setTo(clamp(found, limits)))

  def year(central: Event.Central, plusMinus: Option[Event.PlusMinus]): Either[Problems, Bound] =
    val margin = plusMinus.map(Event.PlusMinus.rawOf).getOrElse(0L).max(0L)
    for
      lo <- shifted(historical = Event.Central.rawOf(central), delta = -margin)
      hi <- shifted(historical = Event.Central.rawOf(central), delta = margin)
    yield Bound(lo = lo, hi = hi)

  def spanOf(start: Option[Bound], end: Option[Bound]): Event.TimeSpan =
    (start.orElse(end), end.orElse(start)) match
      case (Some(first), Some(last)) =>
        val core = Option.when(first.hi.rawValue <= last.lo.rawValue)((first.hi, last.lo))
        Event.TimeSpan(
          notBefore = Some(if first.lo.rawValue <= last.lo.rawValue then first.lo else last.lo),
          beginBy = core.map(_._1),
          endFrom = core.map(_._2),
          notAfter = Some(if last.hi.rawValue >= first.hi.rawValue then last.hi else first.hi)
        )
      case _ => Event.TimeSpan()

  def clamp(span: Event.TimeSpan, limits: Limits): Event.TimeSpan =
    def bounded(year: Year): Year =
      val floored = limits.floor.filter(_.rawValue > year.rawValue).getOrElse(year)
      if floored.rawValue > limits.present.rawValue then limits.present else floored
    Event.TimeSpan(
      notBefore = span.notBefore.map(bounded),
      beginBy = span.beginBy.map(bounded),
      endFrom = span.endFrom.map(bounded),
      notAfter = span.notAfter.map(bounded)
    )

  private def shifted(historical: Long, delta: Long): Either[Problems, Year] =
    val astronomical = (if historical < 0L then historical + 1L else historical) + delta
    val moved = if astronomical <= 0L then astronomical - 1L else astronomical
    Year
      .fromLong(moved)
      .left
      .map(_ => NonEmptyVector.one(Event.Problem.MalformedYear(Event.Malformed.lifted(moved.toString))))
