package com.histmersion
package util.data.exchange

import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import util.nonempty.NonEmptyVector

final case class Span private (start: Option[Year], end: Option[Year]) derives CanEqual:
  def overlaps(other: Span): Span.Overlap =
    if start.zip(other.end).forall((first, last) => !first.follows(last)) &&
      other.start.zip(end).forall((first, last) => !first.follows(last))
    then Span.Overlap.Yes
    else Span.Overlap.No

  def hull(other: Span): Span = new Span(
    start.zip(other.start).map((a, b) => if a.follows(b) then b else a),
    end.zip(other.end).map((a, b) => if a.follows(b) then a else b)
  )

  def narrower(other: Span): Span = if Span.width(other) < Span.width(this) then other else this

object Span:
  enum Overlap derives CanEqual:
    case Yes, No

  def from(start: Option[Year], end: Option[Year]): Either[Problems, Span] =
    start.zip(end).find((first, last) => first.follows(last)) match
      case Some((first, last)) => Left(NonEmptyVector.one(Period.Problem.EndsBeforeStart(start = first, end = last)))
      case None                => Right(new Span(start, end))

  def of(period: Period): Span = new Span(Some(period.start), Some(period.end))

  private def width(span: Span): BigInt =
    span.start.zip(span.end).fold(BigInt(Long.MaxValue) * 2)((first, last) => BigInt(last.rawValue) - first.rawValue)
