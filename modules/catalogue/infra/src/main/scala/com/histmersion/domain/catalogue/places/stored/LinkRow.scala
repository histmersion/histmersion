package com.histmersion
package domain.catalogue.places.stored

import domain.catalogue.places.Place

import io.scalaland.chimney.dsl.*

final case class LinkRow(
    placeId: Place.Id,
    scheme: Place.Link.Scheme,
    externalId: Place.Link.ExternalId,
    relation: Place.Link.Relation,
    importSource: Place.Link.ImportSource,
    importRef: Place.Link.ImportRef,
    importVersion: Option[Place.Link.ImportVersion]
)

object LinkRow:
  type Tuple = (
      (Place.Id, Place.Link.Scheme, Place.Link.ExternalId, Place.Link.Relation),
      (Place.Link.ImportSource, Place.Link.ImportRef, Option[Place.Link.ImportVersion])
  )
  def fromTuple(tuple: Tuple): LinkRow =
    tuple
      .into[LinkRow]
      .withFieldComputed(_.placeId, _._1._1)
      .withFieldComputed(_.scheme, _._1._2)
      .withFieldComputed(_.externalId, _._1._3)
      .withFieldComputed(_.relation, _._1._4)
      .withFieldComputed(_.importSource, _._2._1)
      .withFieldComputed(_.importRef, _._2._2)
      .withFieldComputed(_.importVersion, _._2._3)
      .transform
