package com.histmersion.domain.catalogue.places

final case class CatalogueState(
    places: Map[Place.Id, Place],
    names: Vector[Place.Name],
    relations: Vector[Place.Relation],
    scopeRelations: Vector[Place.ScopeRelation] = Vector.empty,
    renamed: Map[Place.Id, Place.Id] = Map.empty,
    footprints: Vector[Place.Footprint],
    links: Vector[Place.Link],
    overrides: Vector[Place.Override],
    aliases: Map[Place.Alias.Alias, Place.Id],
    removals: Set[Place.Id],
    findingCounts: Map[Place.Id, Int],
    types: Vector[Place.Type],
    descriptions: Vector[Place.Description],
    counts: Map[Place.Id, Place.Entry.Counts]
)

object CatalogueState:
  def empty: CatalogueState = CatalogueState(
    places = Map.empty,
    names = Vector.empty,
    relations = Vector.empty,
    scopeRelations = Vector.empty,
    renamed = Map.empty,
    footprints = Vector.empty,
    links = Vector.empty,
    overrides = Vector.empty,
    aliases = Map.empty,
    removals = Set.empty,
    findingCounts = Map.empty,
    types = Vector.empty,
    descriptions = Vector.empty,
    counts = Map.empty
  )
