package com.histmersion.domain.catalogue

import com.histmersion.domain.catalogue.places.Place

final case class CatalogueState(
    places: Map[Place.Id, Place],
    renamed: Map[Place.Id, Place.Id],
    relations: Vector[Place.Relation]
)

object CatalogueState:
  def empty: CatalogueState = CatalogueState(places = Map.empty, renamed = Map.empty, relations = Vector.empty)
