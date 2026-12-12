package com.histmersion.domain.personal.stored

import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.geo.{Latitude, LatLon, Longitude}
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.personal.Target
import com.histmersion.util.identity.Record

final case class TargetColumns(
    kind: String,
    key: Option[Target.Key],
    uid: Option[Id[Record]],
    latitude: Option[Latitude],
    longitude: Option[Longitude],
    zoom: Option[Target.Zoom],
    start: Option[Year],
    end: Option[Year],
    state: Option[Target.State]
):
  def target: Either[Malformed, Target] =
    for
      stored <- StoredTarget.of(kind).toRight(Malformed.UnknownKind)
      at <- TargetColumns.place(latitude, longitude)
      period <- TargetColumns.span(start = start, end = end)
      target <- shaped(stored, at, period)
    yield target

  def item: Either[Malformed, Target.Item] =
    target.flatMap {
      case Target.Item(kind, key, uid)                                      => Right(Target.Item(kind, key, uid))
      case Target.Point(_, _, _) | Target.View(_, _, _, _) | Target.Span(_) => Left(Malformed.NotAnItem)
    }

  private def shaped(stored: StoredTarget, at: Option[LatLon], period: Option[Period]): Either[Malformed, Target] =
    stored match
      case StoredTarget.Source | StoredTarget.Article | StoredTarget.Event | StoredTarget.Place | StoredTarget.Picture |
          StoredTarget.Goal =>
        stored.item
          .zip(key)
          .map((itemKind, itemKey) => Target.Item(itemKind, itemKey, uid))
          .toRight(Malformed.MissingKey)
      case StoredTarget.Point  => at.toRight(Malformed.MissingPoint).map(Target.Point(_, zoom, period))
      case StoredTarget.View   => Right(Target.View(state = state, at = at, zoom = zoom, period = period))
      case StoredTarget.Period => period.toRight(Malformed.MissingPeriod).map(Target.Span(_))

object TargetColumns:
  def of(target: Target): TargetColumns =
    val kind = StoredTarget.of(target).wire
    target match
      case Target.Item(_, key, uid) =>
        TargetColumns(
          kind = kind,
          key = Some(key),
          uid = uid,
          latitude = None,
          longitude = None,
          zoom = None,
          start = None,
          end = None,
          state = None
        )
      case Target.Point(at, zoom, period) =>
        TargetColumns(
          kind = kind,
          key = None,
          uid = None,
          latitude = Some(at.latitude),
          longitude = Some(at.longitude),
          zoom = zoom,
          start = period.map(_.start),
          end = period.map(_.end),
          state = None
        )
      case Target.View(state, at, zoom, period) =>
        TargetColumns(
          kind = kind,
          key = None,
          uid = None,
          latitude = at.map(_.latitude),
          longitude = at.map(_.longitude),
          zoom = zoom,
          start = period.map(_.start),
          end = period.map(_.end),
          state = state
        )
      case Target.Span(period) =>
        TargetColumns(
          kind = kind,
          key = None,
          uid = None,
          latitude = None,
          longitude = None,
          zoom = None,
          start = Some(period.start),
          end = Some(period.end),
          state = None
        )

  private def place(latitude: Option[Latitude], longitude: Option[Longitude]): Either[Malformed, Option[LatLon]] =
    (latitude, longitude) match
      case (Some(north), Some(east)) => Right(Some(LatLon(north, east)))
      case (None, None)              => Right(None)
      case _                         => Left(Malformed.HalfPoint)

  private def span(start: Option[Year], end: Option[Year]): Either[Malformed, Option[Period]] =
    (start, end) match
      case (Some(first), Some(last)) =>
        Period.from(start = first, end = last).map(Some(_)).left.map(_ => Malformed.EndsBeforeStart)
      case (None, None) => Right(None)
      case _            => Left(Malformed.HalfPeriod)
