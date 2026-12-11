package com.histmersion
package domain.catalogue.events.stored

import domain.catalogue.events.{Event, EventPrecision, EventScale}
import domain.catalogue.places.Place
import domain.kernel.time.Year

final case class EventRow(
    id: Event.Id,
    label: Event.Label,
    kind: Event.Kind,
    notBefore: Option[Year],
    beginBy: Option[Year],
    endFrom: Option[Year],
    notAfter: Option[Year],
    historicity: Event.Historicity,
    placeId: Option[Place.Id],
    parentId: Option[Event.Id],
    description: Option[Event.Description],
    citekey: Option[Event.Citekey],
    scale: Option[Event.Scale],
    placeKind: Option[Place.Kind],
    geomType: Option[String],
    tier: Event.Tier,
    central: Option[Event.Central],
    plusMinus: Option[Event.PlusMinus],
    datingMethod: Option[Event.DatingMethod],
    uncertainty: Option[Long]
):
  def event: Event =
    Event(
      id = id,
      label = label,
      kind = kind,
      timeSpan = Event.TimeSpan(notBefore = notBefore, beginBy = beginBy, endFrom = endFrom, notAfter = notAfter),
      historicity = historicity,
      placeId = placeId,
      parentId = parentId,
      description = description,
      citekey = citekey,
      scale = EventScale.effective(
        stated = scale,
        kind = kind,
        hasParent = EventScale.HasParent.lifted(parentId.isDefined),
        placeKind = placeKind,
        geometryType = geomType
      ),
      scaleStated = if scale.isDefined then Event.ScaleStated.Stated else Event.ScaleStated.Inferred,
      tier = tier,
      precision = EventPrecision.of(uncertainty),
      central = central,
      plusMinus = plusMinus,
      datingMethod = datingMethod,
      names = Vector.empty,
      catalogue = None,
      wikidata = None,
      geometry = None,
      creator = None,
      createdAt = None
    )

object EventRow:
  type Tuple = (
      (
          (Event.Id, Event.Label, Event.Kind, Option[Year]),
          (Option[Year], Option[Year], Option[Year], Event.Historicity)
      ),
      (
          (Option[Place.Id], Option[Event.Id], Option[Event.Description], Option[Event.Citekey]),
          (Option[Event.Scale], Option[Place.Kind], Option[String], Event.Tier)
      )
  )

  def idOf(tuple: Tuple): Event.Id = tuple._1._1._1

  def fromTuple(tuple: Tuple, dating: Option[EventDatingRow] = None): EventRow =
    EventRow(
      id = tuple._1._1._1,
      label = tuple._1._1._2,
      kind = tuple._1._1._3,
      notBefore = tuple._1._1._4,
      beginBy = tuple._1._2._1,
      endFrom = tuple._1._2._2,
      notAfter = tuple._1._2._3,
      historicity = tuple._1._2._4,
      placeId = tuple._2._1._1,
      parentId = tuple._2._1._2,
      description = tuple._2._1._3,
      citekey = tuple._2._1._4,
      scale = tuple._2._2._1,
      placeKind = tuple._2._2._2,
      geomType = tuple._2._2._3,
      tier = tuple._2._2._4,
      central = dating.flatMap(_.central),
      plusMinus = dating.flatMap(_.plusMinus),
      datingMethod = dating.flatMap(_.datingMethod),
      uncertainty = dating.flatMap(_.uncertainty)
    )
