package com.histmersion
package domain.catalogue.events.stored

import domain.catalogue.events.Event

final case class EventDatingRow(
    id: Event.Id,
    central: Option[Event.Central],
    plusMinus: Option[Event.PlusMinus],
    datingMethod: Option[Event.DatingMethod],
    uncertainty: Option[Long],
    geometry: Option[String]
)

object EventDatingRow:
  type Tuple = (
      (Event.Id, Option[Event.Central], Option[Event.PlusMinus], Option[Event.DatingMethod]),
      (Option[Long], Option[String])
  )

  def fromTuple(tuple: Tuple): EventDatingRow =
    EventDatingRow(
      id = tuple._1._1,
      central = tuple._1._2,
      plusMinus = tuple._1._3,
      datingMethod = tuple._1._4,
      uncertainty = tuple._2._1,
      geometry = tuple._2._2
    )
