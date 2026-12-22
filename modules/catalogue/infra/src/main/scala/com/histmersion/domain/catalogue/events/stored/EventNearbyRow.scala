package com.histmersion
package domain.catalogue.events.stored

import domain.catalogue.events.Event
import domain.kernel.time.Year

final case class EventNearbyRow(
    id: Event.Id,
    label: Event.Label,
    kind: Event.Kind,
    timeSpan: Event.TimeSpan,
    vei: Option[Event.CatalogueRef.Vei],
    magnitude: Option[Event.CatalogueRef.Magnitude],
    near: Event.Lead.FindingsNear,
    provider: Event.Catalogue
):
  def found(names: Vector[Event.Names]): Event.Lead.Nearby.Found =
    Event.Lead.Nearby.Found(
      id = id,
      label = label,
      kind = kind,
      names = names,
      timeSpan = timeSpan,
      vei = vei,
      magnitude = magnitude,
      near = near,
      provider = provider
    )

object EventNearbyRow:
  type Tuple = (
      (Event.Id, Event.Label, Event.Kind, Option[Year]),
      (Option[Year], Option[Year], Option[Year]),
      (Option[Int], Option[Double], Int, Event.Catalogue)
  )

  def fromTuple(tuple: Tuple): EventNearbyRow =
    EventNearbyRow(
      id = tuple._1._1,
      label = tuple._1._2,
      kind = tuple._1._3,
      timeSpan = Event.TimeSpan(
        notBefore = tuple._1._4,
        beginBy = tuple._2._1,
        endFrom = tuple._2._2,
        notAfter = tuple._2._3
      ),
      vei = tuple._3._1.map(Event.CatalogueRef.Vei.lifted),
      magnitude = tuple._3._2.map(Event.CatalogueRef.Magnitude.lifted),
      near = Event.Lead.FindingsNear.counted(tuple._3._3),
      provider = tuple._3._4
    )
