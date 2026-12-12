package com.histmersion
package domain.catalogue.events.stored

import domain.catalogue.events.Event

final case class EventGeoRow(
    id: Event.Id,
    lat: Double,
    lon: Double,
    ownGeometry: Boolean,
    placeLabel: Option[String],
    hasArea: Boolean,
    vei: Option[Int],
    magnitude: Option[Double]
)

object EventGeoRow:
  type Tuple = (
      (Event.Id, Double, Double, Boolean),
      (Option[String], Boolean, Option[Int], Option[Double])
  )

  def fromTuple(tuple: Tuple): EventGeoRow =
    EventGeoRow(
      id = tuple._1._1,
      lat = tuple._1._2,
      lon = tuple._1._3,
      ownGeometry = tuple._1._4,
      placeLabel = tuple._2._1,
      hasArea = tuple._2._2,
      vei = tuple._2._3,
      magnitude = tuple._2._4
    )
