package com.histmersion.domain.catalogue

import com.histmersion.domain.catalogue.places.Place

final case class CatalogueState(
    places: Map[Place.Id, Place],
    renamed: Map[Place.Id, Place.Id],
    relations: Vector[Place.Relation],
    names: Map[Place.Id, Vector[Place.Name]],
    contested: Set[Place.Id],
    kinds: Map[Place.Id, Place.Kind],
    spans: Map[Place.Id, Place.Span],
    withdrawn: Set[Place.Id]
)

object CatalogueState:
  def empty: CatalogueState =
    CatalogueState(
      places = Map.empty,
      renamed = Map.empty,
      relations = Vector.empty,
      names = Map.empty,
      contested = Set.empty,
      kinds = Map.empty,
      spans = Map.empty,
      withdrawn = Set.empty
    )
