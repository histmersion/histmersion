package com.histmersion.domain.catalogue.places.stored

import com.histmersion.domain.catalogue.places.Place

final case class LinkRow(
    placeId: Place.Id,
    scheme: String,
    externalId: String,
    relation: String
)

object LinkRow:
  type Tuple = (Place.Id, String, String, String)
  def fromTuple(tuple: Tuple): LinkRow =
    LinkRow(placeId = tuple._1, scheme = tuple._2, externalId = tuple._3, relation = tuple._4)
