package com.histmersion
package domain.catalogue.events.stored

import domain.catalogue.events.Event
import domain.kernel.time.Year

final case class EventLeadRow(
    id: Event.Id,
    label: Event.Label,
    kind: Event.Kind,
    notBefore: Option[Year],
    beginBy: Option[Year],
    endFrom: Option[Year],
    notAfter: Option[Year],
    tier: Event.Tier,
    vei: Option[Int],
    magnitude: Option[Double],
    findingsNear: Int,
    proposed: Int,
    attesting: Int
)

object EventLeadRow:
  type Tuple = (
      (Event.Id, Event.Label, Event.Kind, Option[Year]),
      (Option[Year], Option[Year], Option[Year], Event.Tier),
      (Option[Int], Option[Double], (Int, Int, Int))
  )

  def fromTuple(tuple: Tuple): EventLeadRow =
    EventLeadRow(
      id = tuple._1._1,
      label = tuple._1._2,
      kind = tuple._1._3,
      notBefore = tuple._1._4,
      beginBy = tuple._2._1,
      endFrom = tuple._2._2,
      notAfter = tuple._2._3,
      tier = tuple._2._4,
      vei = tuple._3._1,
      magnitude = tuple._3._2,
      findingsNear = tuple._3._3._1,
      proposed = tuple._3._3._2,
      attesting = tuple._3._3._3
    )
