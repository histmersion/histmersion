package com.histmersion
package domain.library.findings

import com.histmersion.util.database.given
import com.histmersion.domain.catalogue.places.PlaceScope
import com.histmersion.domain.library.search.FilterSql

import com.augustnagro.magnum.*
import com.histmersion.api.library.{Filter, GeoHit}
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
private[findings] object FindingRepo:

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  def findingsFor(filter: Filter, scope: PlaceScope = PlaceScope.empty)(using DbCon): Vector[GeoHit] =
    (FilterSql.findingsFeedQuery(filter, scope).query[GeoFeedRow].run().map(_.toHit))

  @tolerated(LintRule.G3Misplaced, "pending G3 (a function about a type lives on the type)")
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def findingsCount(filter: Filter, scope: PlaceScope = PlaceScope.empty)(using DbCon): RowCount =
    RowCount(FilterSql.findingsCountQuery(filter, scope).query[Int].run().headOption.getOrElse(0))
