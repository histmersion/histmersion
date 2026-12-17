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

  type Description = Description.T
  object Description extends Newtype[String, Pure]
