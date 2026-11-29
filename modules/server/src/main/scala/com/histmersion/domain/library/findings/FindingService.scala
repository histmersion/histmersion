package com.histmersion
package domain.library.findings

import com.histmersion.domain.catalogue.places.PlaceScope
import com.histmersion.util.database.Transactor
import com.histmersion.api.library.{Filter, GeoHit}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
@tolerated(LintRule.Service, "pending G16 (a service is a trait with Implementation and InMemory)")
trait FindingService:
  def feed(filter: Filter, scope: PlaceScope): List[GeoHit]
  def count(filter: Filter, scope: PlaceScope): RowCount

object FindingService:

  def apply(db: Transactor): FindingService = Implementation(db)

  final private class Implementation(db: Transactor) extends FindingService:
    def feed(filter: Filter, scope: PlaceScope): List[GeoHit] = db.read(FindingRepo.findingsFor(filter, scope)).toList
    def count(filter: Filter, scope: PlaceScope): RowCount = db.read(FindingRepo.findingsCount(filter, scope))
