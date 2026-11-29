package com.histmersion
package upstreams.dating

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
object CatalogDating:
  type AstronomicalYear = AstronomicalYear.T
  object AstronomicalYear extends Newtype[Long, Pure]:
    extension (a: T)
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def +(d: YearShift): T = apply(a.value + d.value)
      def midpoint(o: T): T = apply(Math.floorDiv(a.value + o.value, 2L))
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def halfWidth(o: T): YearMargin = YearMargin((o.value - a.value) / 2)
  type HistoricalYear = HistoricalYear.T
  object HistoricalYear extends Newtype[Long, Pure]:
    extension (y: T)
      def min(o: T): T = apply(y.value.min(o.value))
      def max(o: T): T = apply(y.value.max(o.value))
  type XsdYearText = XsdYearText.T
  object XsdYearText extends Newtype[String, Pure]
  type YearMargin = YearMargin.T
  object YearMargin extends Newtype[Long, Pure]:
    extension (m: T) def forward: YearShift = YearShift(m.value)
  type YearShift = YearShift.T
  object YearShift extends Newtype[Long, Pure]:
    extension (d: T) def unary_- : T = apply(-d.value)

  type WikidataPrecision = WikidataPrecision.T
  object WikidataPrecision extends Newtype[Int, Pure]

  final case class Bound(lo: HistoricalYear, hi: HistoricalYear)

  final case class Span(
      notBefore: Option[HistoricalYear] = None,
      beginBy: Option[HistoricalYear] = None,
      endFrom: Option[HistoricalYear] = None,
      notAfter: Option[HistoricalYear] = None
  )

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def year(y: HistoricalYear, plusMinus: Option[YearMargin] = None): Bound =
    val u = plusMinus.filter((_).value > 0).fold(YearShift(0L))(_.forward)
    Bound(shift(y, -u), shift(y, u))

  def span(start: Option[Bound], end: Option[Bound]): Span =
    (start.orElse(end), end.orElse(start)) match
      case (Some(s), Some(e)) =>
        val core = Option.when(s.hi <= e.lo)((s.hi, e.lo))
        Span(Some(s.lo.min(e.lo)), core.map(_._1), core.map(_._2), Some(e.hi.max(s.hi)))
      case _ => Span()

  final case class Limits(present: HistoricalYear, floor: Option[HistoricalYear] = None)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def clamp(ts: Span, l: Limits): Span =
    def c(y: HistoricalYear): HistoricalYear = l.floor.fold(y)(y.max(_)).min(l.present)
    Span(ts.notBefore.map(c), ts.beginBy.map(c), ts.endFrom.map(c), ts.notAfter.map(c))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def centralOf(ts: Span): Option[(HistoricalYear, YearMargin)] =
    val start = (ts.notBefore, ts.beginBy, ts.endFrom, ts.notAfter) match
      case (Some(a), None, None, Some(b)) => Some((a, b))
      case (Some(a), Some(b), _, _)       => Some((a, b))
      case (None, Some(b), _, _)          => Some((b, b))
      case _                              => None
    start.map { (a, b) =>
      val (x, y) = (toAstronomical(a.min(b)), toAstronomical(a.max(b)))
      (fromAstronomical(x.midpoint(y)), x.halfWidth(y))
    }

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def wikidata(isoYear: AstronomicalYear, precision: WikidataPrecision): Bound =
    if (precision).value >= 9 then { val h = fromAstronomical(isoYear); Bound(h, h) }
    else
      val unit = math.pow(10, (9 - (precision).value.max(0)).toDouble).toLong
      val lo = Math.floorDiv((isoYear).value, unit) * unit
      Bound(fromAstronomical(AstronomicalYear(lo - unit)), fromAstronomical(AstronomicalYear(lo + 2 * unit - 1)))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def isoYear(xsd: XsdYearText): Option[AstronomicalYear] =
    val s = (xsd).value.trim
    val neg = s.startsWith("-")
    val digits = (if neg || s.startsWith("+") then s.drop(1) else s).takeWhile(_.isDigit)
    digits.toLongOption.map(v => if neg then AstronomicalYear(-v) else AstronomicalYear(v))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def toAstronomical(h: HistoricalYear): AstronomicalYear = if (h).value < 0 then AstronomicalYear((h).value + 1)
  else if (h).value == 0 then AstronomicalYear((0).toLong)
  else AstronomicalYear((h).value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def fromAstronomical(a: AstronomicalYear): HistoricalYear =
    if (a).value <= 0 then HistoricalYear((a).value - 1) else HistoricalYear((a).value)

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def shift(h: HistoricalYear, d: YearShift): HistoricalYear = fromAstronomical(toAstronomical(h) + d)
