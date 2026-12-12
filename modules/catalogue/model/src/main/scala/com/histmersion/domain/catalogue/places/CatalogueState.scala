package com.histmersion
package domain.catalogue.places

import domain.catalogue.gazetteer.GazetteerService

final case class CatalogueState(
    places: Map[Place.Id, Place] = Map.empty,
    names: Vector[Place.Name] = Vector.empty,
    relations: Vector[Place.Relation] = Vector.empty,
    scopeRelations: Vector[Place.ScopeRelation] = Vector.empty,
    renamed: Map[Place.Id, Place.Id] = Map.empty,
    footprints: Vector[Place.Footprint] = Vector.empty,
    links: Vector[Place.Link] = Vector.empty,
    overrides: Vector[Place.Override] = Vector.empty,
    aliases: Map[Place.Alias.Alias, Place.Id] = Map.empty,
    removals: Set[Place.Id] = Set.empty,
    placements: Map[String, Place.Id] = Map.empty,
    types: Vector[Place.Type] = Vector.empty,
    descriptions: Vector[Place.Description] = Vector.empty,
    counts: Map[Place.Id, Place.Entry.Counts] = Map.empty,
    seenRefs: Map[String, Set[String]] = Map.empty,
    seedVersions: Map[String, Int] = Map.empty,
    gazetteerSources: Vector[GazetteerService.StoredSource] = Vector.empty,
    mediaSites: Set[Place.Id] = Set.empty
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
    placements = Map.empty,
    types = Vector.empty,
    descriptions = Vector.empty,
    counts = Map.empty,
    seenRefs = Map.empty,
    seedVersions = Map.empty,
    gazetteerSources = Vector.empty
  )
