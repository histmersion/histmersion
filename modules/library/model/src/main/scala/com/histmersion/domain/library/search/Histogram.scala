package com.histmersion
package domain.library.search

import domain.kernel.problem.{Outcome, Problem}
import domain.kernel.time.Year
import domain.library.verified.histogram.Bins
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import java.util.Locale

import scala.annotation.tailrec
import scala.math.Ordering.Implicits.infixOrderingOps

final case class Histogram(
    from: Year,
    to: Year,
    width: Histogram.Width,
    bins: Vector[Histogram.Bin],
    unit: Histogram.Unit,
    grouping: Histogram.Grouping,
    depth: Histogram.Depth,
    tree: Tree,
    undated: Histogram.Count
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
    def parsed(word: Option[AxisWord]): Either[Refusal, Grouping] = word match
      case None      => Right(Grouping.Time)
      case Some(raw) => grouping(Some(raw)).toRight(Refusal.UnknownGrouping(raw))

    def grouping(word: Option[AxisWord]): Option[Grouping] =
      word.map(asked => unwrap(asked).trim.toLowerCase(Locale.ROOT)).filter(_.nonEmpty) match
        case None         => Some(Grouping.Time)
        case Some(phrase) =>
          phrase.split(",").map(_.trim).filter(_.nonEmpty).toList match
            case "time" :: Nil             => Some(Grouping.Time)
            case "region" :: Nil           => Some(Grouping.Region)
            case "time" :: "region" :: Nil => Some(Grouping.TimeRegion)
            case "region" :: "time" :: Nil => Some(Grouping.RegionTime)
            case _                         => None

  enum Grouping derives CanEqual:
    case Time, Region, TimeRegion, RegionTime

    def word: AxisWord = this match
      case Time       => AxisWord("time")
      case Region     => AxisWord("region")
      case TimeRegion => AxisWord("time,region")
      case RegionTime => AxisWord("region,time")

    private[search] def barred: Boolean = this match
      case Time | TimeRegion   => true
      case Region | RegionTime => false

    private[search] def regional: Boolean = this match
      case Time                             => false
      case Region | TimeRegion | RegionTime => true

    private[search] def readsOneYear: Boolean = this match
      case Time | TimeRegion   => false
      case Region | RegionTime => true

  type Width = Width.T
  object Width extends Newtype[Long, Pure]:
    def chosen(asked: Option[Width]): Option[Width] = asked.filter(width => unwrap(width) > 0L)

    private[search] def fitting(from: Year, to: Year): Width = carry(Bins.widthFor(to.signed - from.signed).toLong)

    extension (width: Width) private[search] def years: BigInt = BigInt(unwrap(width))

  type Edge = Edge.T
  object Edge extends Newtype[Long, Pure]:
    private[search] def of(signed: BigInt): Edge = carry(signed.toLong)

    extension (edge: Edge) private[search] def signed: BigInt = BigInt(unwrap(edge))

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    private[search] def of(number: Int): Count = carry(number)

    extension (count: Count) private[search] def number: Int = unwrap(count)

  final case class Bin(start: Edge, end: Edge, count: Count)

  final case class Span(start: Option[Year], end: Option[Year])

  final case class Window(earliest: Year, latest: Year, from: Year, to: Year)

  type Depth = Depth.T
  object Depth extends Newtype[Int, Pure]:
    def chosen(asked: Option[Depth], configured: Depth): Depth =
      carry(asked.map(depth => unwrap(depth)).filter(_ > 0).getOrElse(unwrap(configured)).max(1).min(3))

    extension (depth: Depth) private[search] def levels: Int = unwrap(depth).max(1).min(3)

  type Samples = Samples.T
  object Samples extends Newtype[Int, Pure]:
    def chosen(asked: Option[Samples], configured: Samples): Samples =
      carry(asked.map(samples => unwrap(samples)).getOrElse(unwrap(configured)).max(0).min(5))

    extension (samples: Samples) private[search] def most: Int = unwrap(samples).max(0)

  final case class Limits(window: Window, most: Count, depth: Depth, samples: Samples)

  final case class Asked(
      unit: Unit,
      grouping: Grouping,
      filter: Filter,
      width: Option[Width],
      depth: Option[Depth],
      samples: Option[Samples],
      asOf: Option[Edge]
  ):
    private[search] def treeless: Boolean = grouping == Grouping.Time && depth.isEmpty && samples.isEmpty

  enum Refusal extends Problem derives CanEqual:
    case TooManyBins(needed: BigInt, width: Width, most: Count)
    case UnknownGrouping(word: AxisWord)

    def outcome: Outcome = this match
      case TooManyBins(_, _, _) => Outcome.Usage
      case UnknownGrouping(_)   => Outcome.Usage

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
        indices(bins)
          .map(index => index -> ordered.count((start, end) => overlaps(bins, index = index, start = start, end = end)))
          .toMap
    indices(bins).map(index =>
      Bin(
        start = Edge.of(Bins.start(bins, index)),
        end = Edge.of(Bins.end(bins, index)),
        count = Count.of(tallies.getOrElse(index, 0))
      )
    )

  private def overlaps(bins: Bins, index: BigInt, start: BigInt, end: BigInt): Boolean =
    start <= Bins.end(bins, index) && end >= Bins.start(bins, index)

  private[search] def indices(bins: Bins): Vector[BigInt] =
    @tailrec def loop(index: BigInt, found: Vector[BigInt]): Vector[BigInt] =
      if index >= Bins.count(bins) then found else loop(index + 1, found :+ index)
    loop(BigInt(0), Vector.empty)

  private[search] def bounds(span: Span): Option[(BigInt, BigInt)] = (span.start, span.end) match
    case (Some(start), Some(end)) =>
      Some(if start <= end then (start.signed, end.signed) else (end.signed, start.signed))
    case (Some(start), None) => Some((start.signed, start.signed))
    case (None, Some(end))   => Some((end.signed, end.signed))
    case (None, None)        => None
