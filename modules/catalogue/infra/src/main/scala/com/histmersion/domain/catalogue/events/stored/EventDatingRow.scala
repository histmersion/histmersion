package com.histmersion
package domain.catalogue.events.stored

import domain.catalogue.events.{Event, GeometryCodec}
import domain.kernel.problem.Problems
import util.nonempty.NonEmptyVector

final case class EventDatingRow(
    id: Event.Id,
    central: Option[Event.Central],
    plusMinus: Option[Event.PlusMinus],
    datingMethod: Option[Event.DatingMethod],
    uncertainty: Option[Long],
    geometry: Option[Event.Geometry]
)

object EventDatingRow:
  type Tuple = (
      (Event.Id, Option[Event.Central], Option[Event.PlusMinus], Option[Event.DatingMethod]),
      (Option[Long], Option[GeometryCodec.Wkt])
  )

  def fromTuple(tuple: Tuple): Either[Problems, EventDatingRow] =
    val geometry = tuple._2._2 match
      case Some(wkt) => GeometryCodec().fromWkt(wkt).map(Some(_))
      case None      => Right(None)
    geometry.map(parsed =>
      EventDatingRow(
        id = tuple._1._1,
        central = tuple._1._2,
        plusMinus = tuple._1._3,
        datingMethod = tuple._1._4,
        uncertainty = tuple._2._1,
        geometry = parsed
      )
    )

  def decoded(tuples: Vector[Tuple]): Either[Problems, Vector[EventDatingRow]] =
    val rows = tuples.map(fromTuple)
    NonEmptyVector
      .from(rows.flatMap(_.left.toOption.toVector.flatMap(_.toVector)))
      .toLeft(rows.collect { case Right(row) => row })
