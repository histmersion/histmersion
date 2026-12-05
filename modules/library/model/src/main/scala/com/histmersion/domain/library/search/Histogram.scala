package com.histmersion.domain.library.search

import com.histmersion.domain.kernel.problem.{Outcome, Problem}
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.verified.histogram.Bins
import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.util.Locale
import scala.annotation.tailrec
import scala.math.Ordering.Implicits.infixOrderingOps

final case class Histogram(
    from: Year,
    to: Year,
    width: Histogram.Width,
    bins: Vector[Histogram.Bin],
    unit: Histogram.Unit
)

object Histogram:
  enum Unit derives CanEqual:
    case Sources, Findings, Starts

  type UnitWord = UnitWord.T
  object UnitWord extends Newtype[String, Pure]:
    def unit(word: Option[UnitWord]): Option[Unit] =
      word.map(asked => unwrap(asked).trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty) match
        case None | Some("sources") => Some(Unit.Sources)
        case Some("findings")       => Some(Unit.Findings)
        case Some("starts")         => Some(Unit.Starts)
        case Some(_)                => None

  type AxisWord = AxisWord.T
  object AxisWord extends Newtype[String, Pure]:
    def axis(word: Option[AxisWord]): Option[Axis] =
      word.map(asked => unwrap(asked).trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty) match
        case None | Some("time") => Some(Axis.Time)
        case Some(_)             => None

  enum Axis derives CanEqual:
    case Time

  type Width = Width.T
  object Width extends Newtype[Long, Pure]:
    def chosen(asked: Option[Width]): Option[Width] = asked.filter(width => unwrap(width) > 0L)

    private[search] def fitting(from: Year, to: Year): Width = carry(Bins.widthFor(to.signed - from.signed).toLong)

    extension (width: Width) private[search] def years: BigInt = BigInt(unwrap(width))

  type Edge = Edge.T
  object Edge extends Newtype[Long, Pure]:
    private[search] def of(signed: BigInt): Edge = carry(signed.toLong)

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[search] def of(number: Int): Count = carry(number)

    extension (count: Count) private[search] def number: Int = unwrap(count)

  final case class Bin(start: Edge, end: Edge, count: Count)

  final case class Span(start: Option[Year], end: Option[Year])

  final case class Window(earliest: Year, latest: Year, from: Year, to: Year)

  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]

  final case class Limits(window: Window, most: Count, depth: Depth)

  final case class Asked(unit: Unit, filter: Filter, width: Option[Width])

  enum Refusal extends Problem derives CanEqual:
    case TooManyBins(needed: BigInt, width: Width, most: Count)

    def outcome: Outcome = this match
      case TooManyBins(_, _, _) => Outcome.Usage

  def window(asked: Filter.Bounds, limits: Limits): (Year, Year) =
    val one = asked.lower.getOrElse(limits.window.from)
    val other = asked.upper.getOrElse(limits.window.to)
    val (low, high) = if one <= other then (one, other) else (other, one)
    (clamped(low, limits.window), clamped(high, limits.window))

  private def clamped(year: Year, window: Window): Year = window.latest.min(window.earliest.max(year))

  def bins(from: Year, to: Year, width: Width, limits: Limits): Either[Refusal, Bins] =
    val bins = Bins.spanning(from = from.signed, to = to.signed, width = width.years)
    if Bins.count(bins) <= BigInt(limits.most.number.max(1)) then Right(bins)
    else Left(Refusal.TooManyBins(needed = Bins.count(bins), width = width, most = limits.most))

  def counted(spans: Vector[Span], bins: Bins, unit: Unit): Vector[Bin] =
    val ordered = spans.flatMap(bounds)
    val tallies = unit match
      case Unit.Starts =>
        ordered
          .map((start, _) => Bins.index(bins, start))
          .filter(_ >= 0)
          .groupMapReduce(identity)(_ => 1)(_ + _)
      case Unit.Sources | Unit.Findings =>
        indices(bins).map(index => index -> ordered.count((start, end) => overlaps(bins, index, start, end))).toMap
    indices(bins).map(index =>
      Bin(
        start = Edge.of(Bins.start(bins, index)),
        end = Edge.of(Bins.end(bins, index)),
        count = Count.of(tallies.getOrElse(index, 0))
      )
    )

  private def overlaps(bins: Bins, index: BigInt, start: BigInt, end: BigInt): Boolean =
    start <= Bins.end(bins, index) && end >= Bins.start(bins, index)

  private def indices(bins: Bins): Vector[BigInt] =
    @tailrec def loop(index: BigInt, found: Vector[BigInt]): Vector[BigInt] =
      if index >= Bins.count(bins) then found else loop(index + 1, found :+ index)
    loop(BigInt(0), Vector.empty)

  private def bounds(span: Span): Option[(BigInt, BigInt)] = (span.start, span.end) match
    case (Some(start), Some(end)) =>
      Some(if start <= end then (start.signed, end.signed) else (end.signed, start.signed))
    case (Some(start), None) => Some((start.signed, start.signed))
    case (None, Some(end))   => Some((end.signed, end.signed))
    case (None, None)        => None
