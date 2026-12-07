package com.histmersion.upstreams.dating

import com.histmersion.plugin.api.Plugin
import scala.math.pow

object CatalogDating:
  type AstronomicalYear = AstronomicalYear.T
  object AstronomicalYear extends Plugin.Value[Long]
  type HistoricalYear = HistoricalYear.T
  object HistoricalYear extends Plugin.Value[Long]
  type XsdYearText = XsdYearText.T
  object XsdYearText extends Plugin.Value[String]
  type YearMargin = YearMargin.T
  object YearMargin extends Plugin.Value[Long]
  type YearShift = YearShift.T
  object YearShift extends Plugin.Value[Long]
  type WikidataPrecision = WikidataPrecision.T
  object WikidataPrecision extends Plugin.Value[Int]

  final case class Bound(lo: HistoricalYear, hi: HistoricalYear) derives CanEqual
  final case class Span(
      notBefore: Option[HistoricalYear] = None,
      beginBy: Option[HistoricalYear] = None,
      endFrom: Option[HistoricalYear] = None,
      notAfter: Option[HistoricalYear] = None
  ) derives CanEqual
  final case class Limits(present: HistoricalYear, floor: Option[HistoricalYear] = None) derives CanEqual

  def toAstronomical(year: HistoricalYear): AstronomicalYear =
    AstronomicalYear.of(if year.plain < 0 then year.plain + 1L else year.plain)

  def fromAstronomical(year: AstronomicalYear): HistoricalYear =
    HistoricalYear.of(if year.plain <= 0L then year.plain - 1L else year.plain)

  def shift(year: HistoricalYear, delta: YearShift): HistoricalYear =
    fromAstronomical(AstronomicalYear.of(toAstronomical(year).plain + delta.plain))

  def year(central: HistoricalYear, plusMinus: Option[YearMargin] = None): Bound =
    val margin = plusMinus.map(_.plain.max(0L)).getOrElse(0L)
    Bound(lo = shift(central, YearShift.of(-margin)), hi = shift(central, YearShift.of(margin)))

  def span(start: Option[Bound], end: Option[Bound]): Span =
    (start.orElse(end), end.orElse(start)) match
      case (Some(first), Some(last)) =>
        val core = Option.when(first.hi.plain <= last.lo.plain)((first.hi, last.lo))
        Span(
          notBefore = Some(HistoricalYear.of(first.lo.plain.min(last.lo.plain))),
          beginBy = core.map(_._1),
          endFrom = core.map(_._2),
          notAfter = Some(HistoricalYear.of(last.hi.plain.max(first.hi.plain)))
        )
      case _ => Span()

  def clamp(span: Span, limits: Limits): Span =
    def bounded(year: HistoricalYear): HistoricalYear =
      HistoricalYear.of(limits.floor.fold(year.plain)(floor => year.plain.max(floor.plain)).min(limits.present.plain))
    Span(
      notBefore = span.notBefore.map(bounded),
      beginBy = span.beginBy.map(bounded),
      endFrom = span.endFrom.map(bounded),
      notAfter = span.notAfter.map(bounded)
    )

  def centralOf(span: Span): Option[(HistoricalYear, YearMargin)] =
    val bounds = (span.notBefore, span.beginBy, span.endFrom, span.notAfter) match
      case (Some(lo), None, None, Some(hi)) => Some(lo -> hi)
      case (Some(lo), Some(hi), _, _)       => Some(lo -> hi)
      case (None, Some(hi), _, _)           => Some(hi -> hi)
      case _                                => None
    bounds.map { (first, last) =>
      val lo = toAstronomical(HistoricalYear.of(first.plain.min(last.plain))).plain
      val hi = toAstronomical(HistoricalYear.of(first.plain.max(last.plain))).plain
      val middle = (lo & hi) + ((lo ^ hi) >> 1)
      (fromAstronomical(AstronomicalYear.of(middle)), YearMargin.of((hi - lo) / 2L))
    }

  def isoYear(text: XsdYearText): Option[AstronomicalYear] =
    val trimmed = text.plain.trim
    val negative = trimmed.startsWith("-")
    val unsigned = if negative || trimmed.startsWith("+") then trimmed.drop(1) else trimmed
    val digits = unsigned.takeWhile(_.isDigit)
    digits.toLongOption.map(n => AstronomicalYear.of(if negative then -n else n))

  def wikidata(year: AstronomicalYear, precision: WikidataPrecision): Bound =
    if precision.plain >= 9 then
      val exact = fromAstronomical(year)
      Bound(lo = exact, hi = exact)
    else
      val unit = pow(10.0, (9 - precision.plain.max(0)).toDouble).toLong
      val remainder = year.plain % unit
      val floored = year.plain - remainder - (if remainder < 0L then unit else 0L)
      Bound(
        lo = fromAstronomical(AstronomicalYear.of(floored - unit)),
        hi = fromAstronomical(AstronomicalYear.of(floored + 2L * unit - 1L))
      )
