package com.histmersion
package domain.catalogue.events

import domain.kernel.time.Year

object EventPrecision:
  private def preciseUpTo: Long = 50L
  private def approximateUpTo: Long = 500L

  def uncertainty(timeSpan: Event.TimeSpan, plusMinus: Option[Event.PlusMinus]): Option[Long] =
    timeSpan.outer.map { (a, b) =>
      def width(x: Option[Year], y: Option[Year]): Long =
        (for p <- x; q <- y yield astronomical(q.rawValue) - astronomical(p.rawValue)).getOrElse(0L).max(0L)
      val derived =
        if timeSpan.beginBy.isEmpty && timeSpan.endFrom.isEmpty then
          (astronomical(b.rawValue) - astronomical(a.rawValue)).abs / 2
        else width(timeSpan.notBefore, timeSpan.beginBy).max(width(timeSpan.endFrom, timeSpan.notAfter)) / 2
      derived.max(plusMinus.map(p => Event.PlusMinus.rawOf(p)).getOrElse(0L).max(0L))
    }

  private def astronomical(year: Long): Long = if year < 0 then year + 1 else year

  def of(uncertainty: Option[Long]): Event.Precision =
    uncertainty match
      case None                            => Event.Precision.Undated
      case Some(u) if u <= preciseUpTo     => Event.Precision.Precise
      case Some(u) if u <= approximateUpTo => Event.Precision.Approximate
      case _                               => Event.Precision.Imprecise

  private[catalogue] def mapped(precision: Event.Precision): Boolean =
    precision != Event.Precision.Imprecise && precision != Event.Precision.Undated

  private[catalogue] def label(precision: Event.Precision): Option[String] =
    Event.Precision.rawOf(precision) match
      case "imprecise"   => Some("imprecise date")
      case "approximate" => Some("approximate date")
      case _             => None

  def note(
      central: Option[Event.Central],
      plusMinus: Option[Event.PlusMinus],
      method: Option[Event.DatingMethod]
  ): Option[Event.Geo.Dating] = {
    val m = method.map(m => Event.DatingMethod.rawOf(m).trim).filter(_.nonEmpty).map(lowerFirst)
    central match
      case Some(c) =>
        Some(
          Event.Geo.Dating.lifted(
            yearText(Year.lift.parsed(Event.RawYear.lifted(Event.Central.rawOf(c))).getOrElse(Year(1L))) +
              plusMinus.filter(p => Event.PlusMinus.rawOf(p) > 0).fold("")(u => s" ± ${Event.PlusMinus.rawOf(u)}") +
              m.fold("")(x => s" ($x)")
          )
        )
      case None => m.map(x => Event.Geo.Dating.lifted(s"dated by $x"))
  }

  private[catalogue] def yearText(value: Year): String =
    val number = value.rawValue
    if number < 0 then s"${-number} BCE"
    else if number == 0 then "1 BCE"
    else s"$number CE"

  private def lowerFirst(text: String): String =
    text
      .split(" ", -1)
      .map(word =>
        if word.length >= 2 && word.charAt(0).isUpper && word.charAt(1).isLower then
          s"${word.charAt(0).toLower}${word.substring(1)}"
        else word
      )
      .mkString(" ")
