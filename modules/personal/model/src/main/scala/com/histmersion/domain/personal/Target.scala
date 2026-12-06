package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.kernel.Newtype
import com.histmersion.util.identity.{Record, Referables, Reference}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Interval

enum Target derives CanEqual:
  case Item(kind: Reference.Kind, key: Target.Key, uid: Option[Id[Record]])
  case Point(at: LatLon, zoom: Option[Target.Zoom], period: Option[Period])
  case View(state: Option[Target.State], at: Option[LatLon], zoom: Option[Target.Zoom], period: Option[Period])
  case Span(period: Period)

object Target:
  def item(target: Target): Option[Item] = target match
    case Item(kind, key, uid)                        => Some(Item(kind, key, uid))
    case Point(_, _, _) | View(_, _, _, _) | Span(_) => None

  export Reference.{Key, Label}

  extension (item: Item) def reference: Reference = Reference(item.kind, item.key, item.uid)

  def referenced(reference: Reference): Item = Item(reference.kind, reference.key, reference.uid)

  def resolved(target: Target, referables: Referables): Either[Problems, Target] = target match
    case Item(kind, key, uid)                        => referables.resolved(Reference(kind, key, uid)).map(referenced)
    case Point(_, _, _) | View(_, _, _, _) | Span(_) => Right(target)

  enum Shape derives CanEqual:
    case Item(kind: Reference.Kind)
    case Point, View, Span

  def shape(target: Target): Shape = target match
    case Item(kind, _, _) => Shape.Item(kind)
    case Point(_, _, _)   => Shape.Point
    case View(_, _, _, _) => Shape.View
    case Span(_)          => Shape.Span

  final case class Parts(
      shape: Shape,
      key: Option[Key],
      latitude: Option[Latitude],
      longitude: Option[Longitude],
      zoom: Option[Zoom],
      start: Option[Year],
      end: Option[Year],
      state: Option[State]
  )

  def of(parts: Parts): Either[Problems, Target] =
    val at = parts.latitude.zip(parts.longitude).map((latitude, longitude) => LatLon(latitude, longitude))
    val halfPoint = parts.latitude.isDefined != parts.longitude.isDefined
    spanned(parts).flatMap { period =>
      parts.shape match
        case Shape.Item(kind) => parts.key.map(Item(kind, _, None)).toRight(refused(Problem.MissingKey))
        case Shape.Point      =>
          at.map(Point(_, parts.zoom, period)).toRight(refused(Problem.MissingPoint))
        case Shape.View =>
          if halfPoint then Left(refused(Problem.MissingPoint))
          else if parts.state.isEmpty && at.isEmpty then Left(refused(Problem.EmptyView))
          else Right(View(parts.state, at, parts.zoom, period))
        case Shape.Span => period.map(Span(_)).toRight(refused(Problem.MissingPeriod))
    }

  private def spanned(parts: Parts): Either[Problems, Option[Period]] = (parts.start, parts.end) match
    case (Some(start), Some(end)) => Period.from(start = start, end = end).map(Some(_))
    case (None, None)             => Right(None)
    case _                        => Left(refused(Problem.MissingPeriod))

  private def refused(problem: Problem): Problems = NonEmptyVector.one(problem)

  enum Problem extends KernelProblem derives CanEqual:
    case MissingKey, MissingPoint, MissingPeriod, EmptyView, NotAnItem
    case OutOfRange(newtype: Newtype.Name)

    def outcome: Outcome = Outcome.Usage

  type Zoom = Zoom.T
  object Zoom extends Newtype[Double, Interval.Closed[0.0, 24.0]]

  type State = State.T
  object State extends Newtype[String, Pure]
