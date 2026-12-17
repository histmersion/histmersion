package com.histmersion
package api.catalogue.checks

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object CatalogueCheck:
  enum Rule derives CanEqual:
    case PlaceKind, PlaceGridPoint, PlaceImportedPointArea, EventCorrectionConflict

    def description: Description = this match
      case PlaceKind =>
        Description(
          "point-only seed regions that are something else, by their Pleiades types and linked Wikidata item: a people or civic tribe (→ people), a province or diocese (→ polity, with a period), a settlement (→ site), a place Pleiades withdrew as a duplicate (→ merged into its replacement); one line each: id, label, current → proposed kind, why, evidence — `lint --rule place-kind --fix` applies them and re-matches findings to places"
        )
      case PlaceGridPoint =>
        Description(
          "Pleiades places whose point is only the centre of an atlas grid square, where a linked record (Wikidata's coordinate) gives a real point — `lint --rule place-grid-point --fix` moves them there and re-matches findings to places"
        )
      case PlaceImportedPointArea =>
        Description(
          "GeoNames and Wikidata places of an area kind (region, polity, people: `places.sources.point-area-kinds`) stored with only a point — no shape, so no region; the importer no longer keeps them. Listed: the counts by source, kind and dating, every one that holds a finding (and how many of those findings it is the only place of), then a sample — `lint --rule place-imported-point-area --fix` removes them with their names, links and finding matches, in batches, and matches the affected sources' findings again"
        )
      case EventCorrectionConflict =>
        Description(
          "catalogue events a person corrected by hand whose catalogue has since changed the same field to something else — the person's value is still applied; review each (`histmersion events corrections --status conflict`) and either keep it (patch it again) or take the catalogue's (patch the field to the catalogue's value, which retires the correction)"
        )

  enum Placement derives CanEqual:
    case FindingGeocode, FindingUnplaced, FindingPlaceholder

    def description: Description = this match
      case FindingGeocode =>
        Description(
          "findings whose point the OLD geocoder chose for their place name (before #981 it let an alias, a placeholder point or the wrong dated snapshot win) and that the current ranking puts elsewhere; hand-placed points are never listed — `lint --rule finding-geocode --fix` moves them"
        )
      case FindingUnplaced =>
        Description(
          "findings that name a place but have no point, where the gazetteer now knows that name (a re-seed added the English names: Dead Sea, Balkans, Kraków…) — `lint --rule finding-unplaced --fix` gives them the geocoder's point; a finding that has a point is never touched"
        )
      case FindingPlaceholder =>
        Description(
          "findings whose point is a placeholder (an atlas grid square's centre, or the point the geocoder gives a region) and whose place name the gazetteer cannot resolve, or that have none — no site takes them, and the areas that do are only those covering the point; give the finding a place name the gazetteer knows (or the place a name with `places name add`), or a real point"
        )

  type Description = Description.T
  object Description extends Newtype[String, Pure]
